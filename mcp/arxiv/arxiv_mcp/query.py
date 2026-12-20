from __future__ import annotations

import re
from collections.abc import Sequence

MAX_TERM_LENGTH = 200
_CATEGORY_RE = re.compile(r"^[A-Za-z][A-Za-z-]*(?:\.[A-Za-z][A-Za-z0-9-]*)?$")
_CONTROL_RE = re.compile(r"[\x00-\x1f\x7f]+")


def _clean_term(term: str) -> str:
    cleaned = _CONTROL_RE.sub(" ", term).replace('"', " ").strip()
    cleaned = " ".join(cleaned.split())
    if not cleaned:
        raise ValueError("Search term must not be blank")
    if len(cleaned) > MAX_TERM_LENGTH:
        raise ValueError("Search term is too long (max " + str(MAX_TERM_LENGTH) + " characters)")
    return cleaned


def _quote(term: str) -> str:
    return '"' + _clean_term(term) + '"'


def _category(term: str) -> str:
    cleaned = _clean_term(term)
    if not _CATEGORY_RE.match(cleaned):
        raise ValueError("Invalid arXiv category: " + term)
    return cleaned


def build_search_query(
    *,
    categories: Sequence[str] | None = None,
    topics: Sequence[str] | None = None,
    authors: Sequence[str] | None = None,
    exclude_themes: Sequence[str] | None = None,
) -> str:
    groups: list[str] = []
    if categories:
        groups.append("(" + " OR ".join("cat:" + _category(value) for value in categories) + ")")
    if topics:
        groups.append("(" + " OR ".join("all:" + _quote(value) for value in topics) + ")")
    if authors:
        groups.append("(" + " OR ".join("au:" + _quote(value) for value in authors) + ")")
    if not groups:
        raise ValueError("At least one of categories, topics or authors is required")

    query = " AND ".join(groups)
    if exclude_themes:
        exclusions = " OR ".join("all:" + _quote(value) for value in exclude_themes)
        query += " ANDNOT (" + exclusions + ")"
    return query
