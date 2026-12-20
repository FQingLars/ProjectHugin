import asyncio
from pathlib import Path

import httpx
import pytest

from arxiv_mcp.client import ArxivClient, normalize_arxiv_id, parse_feed
from tests.support import SAMPLE_FEED, make_settings


def test_parses_atom_feed_into_papers():
    papers = parse_feed(SAMPLE_FEED)

    assert len(papers) == 2
    first = papers[0]
    assert first.arxiv_id == "2601.00001"
    assert first.title == "Ternary Quantization for Speech"
    assert first.abstract == "We study ternary quantization of neural networks for on-device speech."
    assert first.authors == ["Ivan Petrov", "Anna Sidorova"]
    assert first.categories == ["cs.LG", "cs.CL"]
    assert first.primary_category == "cs.LG"
    assert first.published.isoformat() == "2026-12-18T10:00:00+00:00"
    assert first.updated.isoformat() == "2026-12-19T10:00:00+00:00"
    assert first.pdf_url == "http://arxiv.org/pdf/2601.00001v2"
    assert first.comment == "12 pages, accepted"
    second = papers[1]
    assert second.arxiv_id == "2601.00002"
    assert second.pdf_url == "https://arxiv.org/pdf/2601.00002"


def test_normalizes_arxiv_ids():
    assert normalize_arxiv_id("2601.00001") == "2601.00001"
    assert normalize_arxiv_id("arXiv:2601.00001v3") == "2601.00001"
    assert normalize_arxiv_id("https://arxiv.org/abs/2601.00001v2") == "2601.00001"
    assert normalize_arxiv_id("https://arxiv.org/pdf/2601.00001v2.pdf") == "2601.00001"
    assert normalize_arxiv_id("http://arxiv.org/abs/hep-th/9901001v1") == "hep-th/9901001"
    assert normalize_arxiv_id("hep-th/9901001") == "hep-th/9901001"
    for bad in ["", "   ", "not-an-id", "../etc/passwd", "2601.00001/extra", "math.AG"]:
        with pytest.raises(ValueError):
            normalize_arxiv_id(bad)


def test_rejects_malformed_xml_and_skips_incomplete_entries():
    with pytest.raises(ValueError):
        parse_feed("<feed><entry>")
    feed = """<feed xmlns="http://www.w3.org/2005/Atom">
      <entry><id>http://arxiv.org/abs/2601.00003v1</id></entry>
      <entry><id>http://arxiv.org/abs/2601.00004v1</id><published>2026-12-18T10:00:00Z</published><title>No abstract</title></entry>
    </feed>"""
    papers = parse_feed(feed)
    assert [paper.arxiv_id for paper in papers] == ["2601.00004"]
    assert papers[0].authors == []
    assert papers[0].abstract == ""


def test_fetch_sends_expected_params_and_returns_papers(tmp_path: Path):
    captured: dict[str, object] = {}

    async def handler(request: httpx.Request) -> httpx.Response:
        captured["url"] = str(request.url.copy_with(query=None))
        captured["params"] = dict(request.url.params)
        return httpx.Response(200, text=SAMPLE_FEED)

    async def run():
        http = httpx.AsyncClient(transport=httpx.MockTransport(handler))
        client = ArxivClient(settings=make_settings(tmp_path), http=http)
        try:
            return await client.fetch(
                categories=["cs.LG"],
                topics=["quantization"],
                exclude_themes=["survey"],
                max_results=5,
            )
        finally:
            await http.aclose()

    papers = asyncio.run(run())
    assert len(papers) == 2
    assert captured["url"] == "https://arxiv.test/api/query"
    assert captured["params"] == {
        "search_query": '(cat:cs.LG) AND (all:"quantization") ANDNOT (all:"survey")',
        "start": "0",
        "max_results": "5",
        "sortBy": "submittedDate",
        "sortOrder": "descending",
    }


def test_fetch_raises_on_http_error(tmp_path: Path):
    async def handler(request: httpx.Request) -> httpx.Response:
        return httpx.Response(503, text="unavailable")

    async def run():
        http = httpx.AsyncClient(transport=httpx.MockTransport(handler))
        client = ArxivClient(settings=make_settings(tmp_path), http=http)
        try:
            await client.fetch(categories=["cs.LG"])
        finally:
            await http.aclose()

    with pytest.raises(httpx.HTTPStatusError):
        asyncio.run(run())


def test_fetch_validates_max_results(tmp_path: Path):
    async def run():
        http = httpx.AsyncClient(transport=httpx.MockTransport(lambda request: httpx.Response(500)))
        client = ArxivClient(settings=make_settings(tmp_path), http=http)
        try:
            await client.fetch(categories=["cs.LG"], max_results=0)
        finally:
            await http.aclose()

    with pytest.raises(ValueError):
        asyncio.run(run())
