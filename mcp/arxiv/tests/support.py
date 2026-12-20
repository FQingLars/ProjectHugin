from __future__ import annotations

from datetime import datetime, timezone
from pathlib import Path

from arxiv_mcp.config import Settings
from arxiv_mcp.models import Paper

SAMPLE_FEED = """<?xml version="1.0" encoding="UTF-8"?>
<feed xmlns="http://www.w3.org/2005/Atom" xmlns:arxiv="http://arxiv.org/schemas/atom">
  <title>ArXiv Query</title>
  <entry>
    <id>http://arxiv.org/abs/2601.00001v2</id>
    <updated>2026-12-19T10:00:00Z</updated>
    <published>2026-12-18T10:00:00Z</published>
    <title>Ternary
      Quantization for   Speech</title>
    <summary>
      We study ternary quantization of neural networks for on-device speech.
    </summary>
    <author><name>Ivan Petrov</name></author>
    <author><name>Anna Sidorova</name></author>
    <arxiv:comment>12 pages, accepted</arxiv:comment>
    <arxiv:primary_category term="cs.LG" />
    <category term="cs.LG" />
    <category term="cs.CL" />
    <link href="http://arxiv.org/abs/2601.00001v2" rel="alternate" type="text/html" />
    <link title="pdf" href="http://arxiv.org/pdf/2601.00001v2" rel="related" type="application/pdf" />
  </entry>
  <entry>
    <id>http://arxiv.org/abs/2601.00002v1</id>
    <updated>2026-12-17T09:00:00Z</updated>
    <published>2026-12-17T09:00:00Z</published>
    <title>Efficient Sampling for Diffusion Models</title>
    <summary>A new sampler for diffusion models.</summary>
    <author><name>Maria Ivanova</name></author>
    <arxiv:primary_category term="cs.CV" />
    <category term="cs.CV" />
    <link href="http://arxiv.org/abs/2601.00002v1" rel="alternate" type="text/html" />
  </entry>
</feed>
"""


def make_settings(download_dir: Path) -> Settings:
    return Settings(
        api_url="https://arxiv.test/api/query",
        pdf_base_url="https://arxiv.test/pdf",
        download_dir=download_dir,
        request_timeout=5.0,
        user_agent="Test-Agent",
        max_fetch=100,
    )


def make_paper(
    arxiv_id: str,
    *,
    title: str = "Ternary quantization for speech",
    abstract: str = "We study ternary quantization.",
    authors: tuple[str, ...] = ("Ivan Petrov",),
    categories: tuple[str, ...] = ("cs.LG",),
    published: datetime | None = None,
) -> Paper:
    return Paper(
        arxiv_id=arxiv_id,
        title=title,
        abstract=abstract,
        authors=list(authors),
        categories=list(categories),
        primary_category=categories[0] if categories else None,
        published=published or datetime(2026, 12, 18, 10, 0, tzinfo=timezone.utc),
        pdf_url="https://arxiv.org/pdf/" + arxiv_id,
    )
