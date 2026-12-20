from __future__ import annotations

from collections.abc import Callable, Sequence
from datetime import datetime, timedelta, timezone

from .client import ArxivClient, normalize_arxiv_id
from .models import DownloadResult, FetchAndRankResult
from .query import build_search_query
from .ranking import rank_papers

MAX_LIMIT = 50


class ArxivService:
    def __init__(
        self,
        client: ArxivClient,
        *,
        now: Callable[[], datetime] | None = None,
    ) -> None:
        self.client = client
        self._now = now or (lambda: datetime.now(timezone.utc))

    def _current_time(self) -> datetime:
        value = self._now()
        return value.replace(tzinfo=timezone.utc) if value.tzinfo is None else value.astimezone(timezone.utc)

    async def fetch_and_rank(
        self,
        *,
        categories: Sequence[str] | None = None,
        topics: Sequence[str] | None = None,
        authors: Sequence[str] | None = None,
        exclude_themes: Sequence[str] | None = None,
        exclude_ids: Sequence[str] | None = None,
        limit: int = 8,
        lookback_days: int | None = None,
    ) -> FetchAndRankResult:
        if not 1 <= limit <= MAX_LIMIT:
            raise ValueError("limit must be between 1 and " + str(MAX_LIMIT))
        if lookback_days is not None and lookback_days < 0:
            raise ValueError("lookback_days must be non-negative")

        category_list = list(categories or [])
        topic_list = list(topics or [])
        author_list = list(authors or [])
        exclude_list = list(exclude_themes or [])
        search_query = build_search_query(
            categories=category_list,
            topics=topic_list,
            authors=author_list,
            exclude_themes=exclude_list,
        )
        excluded_ids = {normalize_arxiv_id(value) for value in (exclude_ids or [])}

        fetch_count = min(
            self.client.settings.max_fetch,
            max(limit * 4, len(excluded_ids) + limit, 10),
        )
        papers = await self.client.fetch(
            categories=category_list,
            topics=topic_list,
            authors=author_list,
            exclude_themes=exclude_list,
            max_results=fetch_count,
        )
        fetched = len(papers)
        now = self._current_time()
        if lookback_days is not None:
            cutoff = now - timedelta(days=lookback_days)
            papers = [paper for paper in papers if paper.published >= cutoff]
        papers = [paper for paper in papers if paper.arxiv_id not in excluded_ids]

        ranked, _ = rank_papers(
            papers,
            topics=topic_list,
            categories=category_list,
            authors=author_list,
            exclude_themes=exclude_list,
            now=now,
        )
        filtered_out = fetched - len(ranked)
        return FetchAndRankResult(
            query=search_query,
            fetched=fetched,
            filtered_out=filtered_out,
            papers=ranked[:limit],
        )

    async def download_pdf(self, arxiv_id: str) -> DownloadResult:
        return await self.client.download_pdf(arxiv_id)
