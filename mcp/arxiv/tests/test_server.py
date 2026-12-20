import asyncio
import json
from pathlib import Path

import httpx
from fastmcp import Client

from arxiv_mcp.client import ArxivClient
from arxiv_mcp.server import create_server
from arxiv_mcp.service import ArxivService
from tests.support import SAMPLE_FEED, make_settings


def _result_payload(result) -> dict:
    data = getattr(result, "data", None)
    if isinstance(data, dict):
        return data
    if hasattr(data, "model_dump"):
        return data.model_dump()
    content = getattr(result, "content", None)
    if content:
        text = getattr(content[0], "text", None)
        if text:
            return json.loads(text)
    raise AssertionError("unexpected call_tool result: " + repr(result))


def test_server_lists_tools_and_calls_them(tmp_path: Path):
    http_holder = {}

    async def handler(request: httpx.Request) -> httpx.Response:
        if "/api/query" in str(request.url):
            return httpx.Response(200, text=SAMPLE_FEED)
        return httpx.Response(200, content=b"%PDF-1.4 server-pdf")

    async def run():
        http = httpx.AsyncClient(transport=httpx.MockTransport(handler))
        settings = make_settings(tmp_path / "pdfs")
        client = ArxivClient(settings=settings, http=http)
        service = ArxivService(client)
        server = create_server(service=service)
        try:
            async with Client(server) as mcp_client:
                tools = await mcp_client.list_tools()
                names = {tool.name for tool in tools}
                fetch_tool = next(tool for tool in tools if tool.name == "fetch_and_rank")
                properties = fetch_tool.input_schema.get("properties", {})
                result = await mcp_client.call_tool(
                    "fetch_and_rank",
                    {
                        "categories": ["cs.LG"],
                        "topics": ["quantization"],
                        "limit": 1,
                        "lookback_days": None,
                    },
                )
                download = await mcp_client.call_tool("download_pdf", {"arxiv_id": "2601.00001"})
                return names, set(properties), _result_payload(result), _result_payload(download)
        finally:
            await http.aclose()

    names, properties, fetched, downloaded = asyncio.run(run())
    assert names == {"fetch_and_rank", "download_pdf"}
    assert {"categories", "topics", "authors", "exclude_themes", "exclude_ids", "limit", "lookback_days"} <= properties
    assert fetched["fetched"] == 2
    assert fetched["filtered_out"] == 0
    assert len(fetched["papers"]) == 1
    assert fetched["papers"][0]["arxiv_id"] == "2601.00001"
    assert downloaded["arxiv_id"] == "2601.00001"
    assert downloaded["bytes"] == len(b"%PDF-1.4 server-pdf")
    assert Path(downloaded["path"]).read_bytes() == b"%PDF-1.4 server-pdf"
