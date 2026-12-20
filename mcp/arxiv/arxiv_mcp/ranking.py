from __future__ import annotations

from collections.abc import Sequence
from dataclasses import dataclass
from datetime import datetime, timezone

from .models import Paper, RankedPaper


@dataclass(frozen=True)
class RankingWeights:
    title_topic: float = 3.0
    abstract_topic: float = 1.0
    category_match: float = 2.0
    author_match: float = 3.0
    recency_max: float = 2.0
    recency_half_life_days: float = 7.0


def _norm(text: str) -> str:
    return " ".join(text.casefold().split())


def _as_utc(value: datetime) -> datetime:
    if value.tzinfo is None:
        return value.replace(tzinfo=timezone.utc)
    return value.astimezone(timezone.utc)


def rank_papers(
    papers: Sequence[Paper],
    *,
    topics: Sequence[str] = (),
    categories: Sequence[str] = (),
    authors: Sequence[str] = (),
    exclude_themes: Sequence[str] = (),
    now: datetime | None = None,
    weights: RankingWeights = RankingWeights(),
) -> tuple[list[RankedPaper], int]:
    current_time = _as_utc(now or datetime.now(timezone.utc))
    topic_phrases = [(_norm(topic), topic) for topic in topics if _norm(topic)]
    excluded_phrases = [_norm(theme) for theme in exclude_themes if _norm(theme)]
    preferred_categories = {category.casefold() for category in categories}
    preferred_authors = [_norm(author) for author in authors if _norm(author)]

    ranked: list[RankedPaper] = []
    filtered_out = 0
    for paper in papers:
        title = _norm(paper.title)
        abstract = _norm(paper.abstract)
        if any(phrase in title or phrase in abstract for phrase in excluded_phrases):
            filtered_out += 1
            continue

        score = 0.0
        matched_topics: list[str] = []
        for normalized, original in topic_phrases:
            hit = False
            if normalized in title:
                score += weights.title_topic
                hit = True
            if normalized in abstract:
                score += weights.abstract_topic
                hit = True
            if hit:
                matched_topics.append(original)

        if preferred_categories and any(category.casefold() in preferred_categories for category in paper.categories):
            score += weights.category_match

        matched_authors: list[str] = []
        for author in paper.authors:
            normalized_author = _norm(author)
            if any(preferred in normalized_author for preferred in preferred_authors):
                matched_authors.append(author)
        if matched_authors:
            score += weights.author_match

        age_days = max(0.0, (current_time - _as_utc(paper.published)).total_seconds() / 86400.0)
        score += weights.recency_max * (0.5 ** (age_days / weights.recency_half_life_days))
        ranked.append(
            RankedPaper(
                **paper.model_dump(),
                score=round(score, 4),
                matched_topics=matched_topics,
                matched_authors=matched_authors,
                recency_days=round(age_days, 2),
            )
        )

    ranked.sort(key=lambda paper: (-paper.score, -_as_utc(paper.published).timestamp(), paper.arxiv_id))
    return ranked, filtered_out
