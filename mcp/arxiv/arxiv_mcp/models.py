from __future__ import annotations

from datetime import datetime

from pydantic import BaseModel, Field


class Paper(BaseModel):
    arxiv_id: str
    title: str
    abstract: str
    authors: list[str] = Field(default_factory=list)
    categories: list[str] = Field(default_factory=list)
    primary_category: str | None = None
    published: datetime
    updated: datetime | None = None
    pdf_url: str
    comment: str | None = None


class RankedPaper(Paper):
    score: float = 0.0
    matched_topics: list[str] = Field(default_factory=list)
    matched_authors: list[str] = Field(default_factory=list)
    recency_days: float | None = None


class FetchAndRankResult(BaseModel):
    query: str
    fetched: int
    filtered_out: int
    papers: list[RankedPaper]


class DownloadResult(BaseModel):
    arxiv_id: str
    path: str
    bytes: int
    already_existed: bool
