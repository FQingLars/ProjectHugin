import asyncio
from datetime import datetime, timezone
from pathlib import Path

import httpx
import pytest

from arxiv_mcp.client import ArxivClient
from arxiv_mcp.service import ArxivService
from tests.support import make_settings

FEED = """<?xml version="1.0" encoding="UTF-8"?>
<feed xmlns="http://www.w3.org/2005/Atom" xmlns:arxiv="http://arxiv.org/schemas/atom">
  <entry>
    <id>http://arxiv.org/abs/2601.00001v1</id>
    <published>2026-12-18T10:00:00Z</published>
    <title>Ternary quantization for speech</title>
    <summary>We study ternary quantization.</summary>
    <author><name>Ivan Petrov</name></author>
    <arxiv:primary_category term="cs.LG" />
    <category term="cs.LG" />
  </entry>
  <entry>
    <id>http://arxiv.org/abs/2601.00002v1</id>
    <published>2026-12-19T10:00:00Z</published>
    <title>Seen paper about quantization</title>
    <summary>Already seen by the user.</summary>
    <author><name>Maria Ivanova</name></author>
    <arxiv:primary_category term="cs.LG" />
    <category term="cs.LG" />
  </entry>
  <entry>
    <id>http://arxiv.org/abs/2601.00003v1</id>
    <published>2026-11-01T10:00:00Z</published>
    <title>Old paper about quantization</title>
    <summary>Outside lookback window.</summary>
    <author><name>Ivan Petrov</name></author>
    <arxiv:primary_category term="cs.LG" />
    <category term="cs.LG" />
  </entry>
  <entry>
    <id>http://arxiv.org/abs/2601.00004v1</id>
    <published>2026-12-17T10:00:00Z</published>
    <title>A survey of quantization</title>
    <summary>Survey paper.</summary>
    <author><name>Ivan Petrov</name></author>
    <arxiv:primary_category term="cs.LG" />
    <category term="cs.LG" />
  </entry>
</feed>
"""


def _service(tmp_path: Path, captured: dict[str, str] | None = None) -> ArxivService:
    async def handler(request: httpx.Request) -> httpx.Response:
        if captured is not None:
            captured.update(dict(request.url.params))
        return httpx.Response(200, text=FEED)

    http = httpx.AsyncClient(transport=httpx.MockTransport(handler))
    client = ArxivClient(settings=make_settings(tmp_path), http=http)
    fixed_now = datetime(2026, 12, 20, 12, 0, tzinfo=timezone.utc)
    return ArxivService(client, now=lambda: fixed_now)


def test_fetch_and_rank_filters_seen_old_and_excluded_themes(tmp_path: Path):
    captured: dict[str, str] = {}
    service = _service(tmp_path, captured)

    async def run():
        try:
            return await service.fetch_and_rank(
                categories=["cs.LG"],
                topics=["quantization"],
                exclude_themes=["survey"],
                exclude_ids=["2601.00002v3"],
                limit=2,
                lookback_days=7,
            )
        finally:
            await service.client.aclose()

    result = asyncio.run(run())
    assert result.query == '(cat:cs.LG) AND (all:"quantization") ANDNOT (all:"survey")'
    assert result.fetched == 4
    assert result.filtered_out == 3
    assert [paper.arxiv_id for paper in result.papers] == ["2601.00001"]
    assert result.papers[0].score > 0
    assert captured["max_results"] == "10"
    assert captured["search_query"] == result.query


def test_fetch_and_rank_respects_limit_and_fetches_more_when_excluding_ids(tmp_path: Path):
    captured: dict[str, str] = {}
    service = _service(tmp_path, captured)

    async def run():
        try:
            return await service.fetch_and_rank(
                categories=["cs.LG"],
                exclude_ids=[f"2601.{index:05d}" for index in range(15)],
                limit=5,
                lookback_days=None,
            )
        finally:
            await service.client.aclose()

    result = asyncio.run(run())
    assert captured["max_results"] == str(min(100, max(5 * 4, 15 + 5, 10)))
    assert len(result.papers) <= 5


def test_fetch_and_rank_validates_arguments(tmp_path: Path):
    service = _service(tmp_path)

    async def run(**kwargs):
        try:
            await service.fetch_and_rank(**kwargs)
        finally:
            await service.client.aclose()

    with pytest.raises(ValueError):
        asyncio.run(run(categories=[], topics=[], authors=[]))
    with pytest.raises(ValueError):
        asyncio.run(run(categories=["cs.LG"], limit=0))
    with pytest.raises(ValueError):
        asyncio.run(run(categories=["cs.LG"], limit=51))
    with pytest.raises(ValueError):
        asyncio.run(run(categories=["cs.LG"], lookback_days=-1))
