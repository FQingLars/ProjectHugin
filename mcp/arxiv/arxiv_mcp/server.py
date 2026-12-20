from __future__ import annotations

import argparse
import os
from collections.abc import AsyncIterator, Sequence
from contextlib import asynccontextmanager
from typing import Annotated

from fastmcp import Context, FastMCP
from pydantic import Field

from .client import ArxivClient
from .config import Settings
from .models import DownloadResult, FetchAndRankResult
from .service import ArxivService

INSTRUCTIONS = (
    "arXiv tools for Hugin: fetch_and_rank finds recent preprints matching the user's "
    "interests, ranks them, and filters out already seen IDs; download_pdf saves a paper "
    "to the server's configured download directory. Hugin exposes these tools as "
    "arxiv.fetch_and_rank and arxiv.download_pdf."
)


def create_server(service: ArxivService | None = None) -> FastMCP:
    @asynccontextmanager
    async def lifespan(server: FastMCP) -> AsyncIterator[dict[str, ArxivService]]:
        if service is not None:
            yield {"service": service}
            return
        client = ArxivClient(settings=Settings.from_env())
        try:
            yield {"service": ArxivService(client)}
        finally:
            await client.aclose()

    mcp = FastMCP("hugin-arxiv", instructions=INSTRUCTIONS, lifespan=lifespan)

    @mcp.tool(
        name="fetch_and_rank",
        description=(
            "Fetch recent arXiv preprints matching categories, topics and authors, "
            "exclude seen IDs and unwanted themes, rank by relevance and recency, "
            "and return the top abstracts."
        ),
    )
    async def fetch_and_rank(
        ctx: Context,
        categories: Annotated[
            list[str] | None,
            Field(description="arXiv categories, e.g. cs.LG, cs.CL, stat.ML."),
        ] = None,
        topics: Annotated[
            list[str] | None,
            Field(description="Topic phrases to search in titles and abstracts."),
        ] = None,
        authors: Annotated[
            list[str] | None,
            Field(description="Preferred author names."),
        ] = None,
        exclude_themes: Annotated[
            list[str] | None,
            Field(description="Phrases that disqualify a paper when found in title or abstract."),
        ] = None,
        exclude_ids: Annotated[
            list[str] | None,
            Field(description="Already seen arXiv IDs (with or without version/URL) to skip."),
        ] = None,
        limit: Annotated[
            int,
            Field(ge=1, le=50, description="Maximum number of ranked papers to return."),
        ] = 8,
        lookback_days: Annotated[
            int | None,
            Field(ge=0, description="Only include papers published within the last N days; null disables the cutoff."),
        ] = 14,
    ) -> FetchAndRankResult:
        arxiv_service: ArxivService = ctx.lifespan_context["service"]
        return await arxiv_service.fetch_and_rank(
            categories=categories,
            topics=topics,
            authors=authors,
            exclude_themes=exclude_themes,
            exclude_ids=exclude_ids,
            limit=limit,
            lookback_days=lookback_days,
        )

    @mcp.tool(
        name="download_pdf",
        description="Download an arXiv paper PDF into the configured download directory and return its path.",
    )
    async def download_pdf(
        ctx: Context,
        arxiv_id: Annotated[
            str,
            Field(description="arXiv ID such as 2401.12345, 2401.12345v2 or hep-th/9901001."),
        ],
    ) -> DownloadResult:
        arxiv_service: ArxivService = ctx.lifespan_context["service"]
        return await arxiv_service.download_pdf(arxiv_id)

    return mcp


def main(argv: Sequence[str] | None = None) -> None:
    parser = argparse.ArgumentParser(description="Run the Hugin arXiv MCP server")
    parser.add_argument(
        "--transport",
        default=os.environ.get("ARXIV_MCP_TRANSPORT", "stdio"),
        choices=["stdio", "http", "streamable-http", "sse"],
    )
    parser.add_argument("--host", default=os.environ.get("ARXIV_MCP_HOST", "127.0.0.1"))
    parser.add_argument("--port", type=int, default=int(os.environ.get("ARXIV_MCP_PORT", "8000")))
    args = parser.parse_args(argv)
    mcp = create_server()
    if args.transport == "stdio":
        mcp.run(transport="stdio", show_banner=False)
    else:
        mcp.run(transport=args.transport, host=args.host, port=args.port, show_banner=False)


if __name__ == "__main__":
    main()
