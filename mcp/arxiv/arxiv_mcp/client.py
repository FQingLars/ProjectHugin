from __future__ import annotations

import re
import xml.etree.ElementTree as ET
from collections.abc import Sequence
from datetime import datetime, timezone
from urllib.parse import quote

import httpx

from .config import Settings
from .models import DownloadResult, Paper
from .query import build_search_query

ATOM = "{http://www.w3.org/2005/Atom}"
ARXIV = "{http://arxiv.org/schemas/atom}"

_NEW_ID_RE = re.compile(r"^\d{4}\.\d{4,5}$")
_OLD_ID_RE = re.compile(r"^[a-z-]+(?:\.[A-Z]{2})?/\d{7}$")
_ABS_PREFIXES = (
    "arXiv:",
    "arxiv:",
    "https://arxiv.org/abs/",
    "http://arxiv.org/abs/",
    "https://arxiv.org/pdf/",
    "http://arxiv.org/pdf/",
    "https://export.arxiv.org/abs/",
    "http://export.arxiv.org/abs/",
    "arxiv.org/abs/",
    "arxiv.org/pdf/",
)


def normalize_arxiv_id(value: str) -> str:
    raw = (value or "").strip()
    if not raw:
        raise ValueError("arXiv id must not be empty")
    for prefix in _ABS_PREFIXES:
        if raw.startswith(prefix):
            raw = raw[len(prefix):]
            break
    raw = raw.split("?", 1)[0].split("#", 1)[0].rstrip("/")
    if raw.endswith(".pdf"):
        raw = raw[:-4]
    raw = re.sub(r"v\d+$", "", raw)
    if not (_NEW_ID_RE.match(raw) or _OLD_ID_RE.match(raw)):
        raise ValueError("Invalid arXiv id: " + value)
    return raw


def _clean_text(text: str | None) -> str:
    return " ".join((text or "").split())


def _parse_datetime(text: str | None) -> datetime | None:
    if not text or not text.strip():
        return None
    raw = text.strip()
    if raw.endswith("Z"):
        raw = raw[:-1] + "+00:00"
    parsed = datetime.fromisoformat(raw)
    if parsed.tzinfo is None:
        parsed = parsed.replace(tzinfo=timezone.utc)
    return parsed.astimezone(timezone.utc)


def parse_feed(xml_text: str) -> list[Paper]:
    try:
        root = ET.fromstring(xml_text)
    except ET.ParseError as exc:
        raise ValueError("Invalid arXiv API response: " + str(exc)) from exc

    papers: list[Paper] = []
    for entry in root.findall(ATOM + "entry"):
        raw_id = (entry.findtext(ATOM + "id") or "").strip()
        if not raw_id:
            continue
        try:
            arxiv_id = normalize_arxiv_id(raw_id)
        except ValueError:
            continue
        published = _parse_datetime(entry.findtext(ATOM + "published"))
        if published is None:
            continue
        title = _clean_text(entry.findtext(ATOM + "title"))
        abstract = _clean_text(entry.findtext(ATOM + "summary"))
        authors = [
            _clean_text(author.findtext(ATOM + "name"))
            for author in entry.findall(ATOM + "author")
        ]
        authors = [author for author in authors if author]
        categories: list[str] = []
        for category in entry.findall(ATOM + "category"):
            term = category.attrib.get("term")
            if term and term not in categories:
                categories.append(term)
        primary_element = entry.find(ARXIV + "primary_category")
        primary = primary_element.attrib.get("term") if primary_element is not None else None
        if primary is None and categories:
            primary = categories[0]
        pdf_url = ""
        for link in entry.findall(ATOM + "link"):
            if link.attrib.get("title") == "pdf" or link.attrib.get("type") == "application/pdf":
                pdf_url = link.attrib.get("href", "")
                break
        if not pdf_url:
            pdf_url = "https://arxiv.org/pdf/" + arxiv_id
        comment = _clean_text(entry.findtext(ARXIV + "comment")) or None
        papers.append(
            Paper(
                arxiv_id=arxiv_id,
                title=title,
                abstract=abstract,
                authors=authors,
                categories=categories,
                primary_category=primary,
                published=published,
                updated=_parse_datetime(entry.findtext(ATOM + "updated")),
                pdf_url=pdf_url,
                comment=comment,
            )
        )
    return papers


class ArxivClient:
    def __init__(self, settings: Settings | None = None, http: httpx.AsyncClient | None = None) -> None:
        self.settings = settings or Settings.from_env()
        self._owns_http = http is None
        self._http = http or httpx.AsyncClient(
            timeout=self.settings.request_timeout,
            headers={"User-Agent": self.settings.user_agent},
            follow_redirects=True,
        )

    @property
    def http(self) -> httpx.AsyncClient:
        return self._http

    async def aclose(self) -> None:
        if self._owns_http:
            await self._http.aclose()

    async def __aenter__(self) -> "ArxivClient":
        return self

    async def __aexit__(self, exc_type, exc, tb) -> None:
        await self.aclose()

    async def fetch(
        self,
        *,
        categories: Sequence[str] | None = None,
        topics: Sequence[str] | None = None,
        authors: Sequence[str] | None = None,
        exclude_themes: Sequence[str] | None = None,
        max_results: int = 10,
    ) -> list[Paper]:
        if max_results <= 0:
            raise ValueError("max_results must be positive")
        search_query = build_search_query(
            categories=categories,
            topics=topics,
            authors=authors,
            exclude_themes=exclude_themes,
        )
        params = {
            "search_query": search_query,
            "start": "0",
            "max_results": str(max_results),
            "sortBy": "submittedDate",
            "sortOrder": "descending",
        }
        response = await self._http.get(self.settings.api_url, params=params)
        response.raise_for_status()
        return parse_feed(response.text)

    async def download_pdf(self, arxiv_id: str) -> DownloadResult:
        canonical = normalize_arxiv_id(arxiv_id)
        target_dir = self.settings.download_dir
        target_dir.mkdir(parents=True, exist_ok=True)
        target = target_dir / (canonical.replace("/", "_") + ".pdf")
        if target.exists() and target.stat().st_size >= 4 and target.read_bytes()[:4] == b"%PDF":
            return DownloadResult(
                arxiv_id=canonical,
                path=str(target),
                bytes=target.stat().st_size,
                already_existed=True,
            )
        url = self.settings.pdf_base_url + "/" + quote(canonical, safe="/") + ".pdf"
        tmp = target.with_name(target.name + ".part")
        total = 0
        try:
            async with self._http.stream("GET", url) as response:
                response.raise_for_status()
                with tmp.open("wb") as handle:
                    first_chunk = True
                    async for chunk in response.aiter_bytes():
                        if not chunk:
                            continue
                        if first_chunk:
                            first_chunk = False
                            if not chunk.startswith(b"%PDF"):
                                raise ValueError("Response from arXiv is not a PDF file")
                        handle.write(chunk)
                        total += len(chunk)
            if total == 0:
                raise ValueError("Empty PDF response")
            tmp.replace(target)
        finally:
            if tmp.exists():
                tmp.unlink(missing_ok=True)
        return DownloadResult(
            arxiv_id=canonical,
            path=str(target),
            bytes=total,
            already_existed=False,
        )
