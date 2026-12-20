import asyncio
from pathlib import Path

import httpx
import pytest

from arxiv_mcp.client import ArxivClient
from tests.support import make_settings


def test_downloads_pdf_atomically_and_reuses_existing_file(tmp_path: Path):
    requests: list[str] = []
    pdf_bytes = b"%PDF-1.7\nhello arxiv\n"

    async def handler(request: httpx.Request) -> httpx.Response:
        requests.append(str(request.url))
        return httpx.Response(200, content=pdf_bytes)

    async def run():
        http = httpx.AsyncClient(transport=httpx.MockTransport(handler))
        client = ArxivClient(settings=make_settings(tmp_path / "pdfs"), http=http)
        try:
            first = await client.download_pdf("2601.00001v2")
            second = await client.download_pdf("https://arxiv.org/abs/2601.00001")
            return first, second
        finally:
            await http.aclose()

    first, second = asyncio.run(run())
    target = tmp_path / "pdfs" / "2601.00001.pdf"
    assert first.arxiv_id == "2601.00001"
    assert first.path == str(target)
    assert first.bytes == len(pdf_bytes)
    assert first.already_existed is False
    assert target.read_bytes() == pdf_bytes
    assert not (tmp_path / "pdfs" / "2601.00001.pdf.part").exists()
    assert second.already_existed is True
    assert requests == ["https://arxiv.test/pdf/2601.00001.pdf"]


def test_old_style_id_uses_safe_filename_and_path_url(tmp_path: Path):
    requests: list[str] = []

    async def handler(request: httpx.Request) -> httpx.Response:
        requests.append(str(request.url))
        return httpx.Response(200, content=b"%PDF-1.4 old")

    async def run():
        http = httpx.AsyncClient(transport=httpx.MockTransport(handler))
        client = ArxivClient(settings=make_settings(tmp_path), http=http)
        try:
            return await client.download_pdf("hep-th/9901001")
        finally:
            await http.aclose()

    result = asyncio.run(run())
    assert result.path == str(tmp_path / "hep-th_9901001.pdf")
    assert Path(result.path).read_bytes() == b"%PDF-1.4 old"
    assert requests == ["https://arxiv.test/pdf/hep-th/9901001.pdf"]


def test_rejects_non_pdf_response_and_cleans_partial_file(tmp_path: Path):
    async def handler(request: httpx.Request) -> httpx.Response:
        return httpx.Response(200, content=b"<html>not a pdf</html>")

    async def run():
        http = httpx.AsyncClient(transport=httpx.MockTransport(handler))
        client = ArxivClient(settings=make_settings(tmp_path), http=http)
        try:
            await client.download_pdf("2601.00001")
        finally:
            await http.aclose()

    with pytest.raises(ValueError, match="not a PDF"):
        asyncio.run(run())
    assert list(tmp_path.glob("*.pdf*")) == []


def test_rejects_invalid_id_without_http_call(tmp_path: Path):
    called = False

    async def handler(request: httpx.Request) -> httpx.Response:
        nonlocal called
        called = True
        return httpx.Response(200, content=b"%PDF-1.4")

    async def run():
        http = httpx.AsyncClient(transport=httpx.MockTransport(handler))
        client = ArxivClient(settings=make_settings(tmp_path), http=http)
        try:
            await client.download_pdf("../secret")
        finally:
            await http.aclose()

    with pytest.raises(ValueError):
        asyncio.run(run())
    assert called is False


def test_propagates_http_error(tmp_path: Path):
    async def handler(request: httpx.Request) -> httpx.Response:
        return httpx.Response(404, text="not found")

    async def run():
        http = httpx.AsyncClient(transport=httpx.MockTransport(handler))
        client = ArxivClient(settings=make_settings(tmp_path), http=http)
        try:
            await client.download_pdf("2601.00001")
        finally:
            await http.aclose()

    with pytest.raises(httpx.HTTPStatusError):
        asyncio.run(run())
    assert list(tmp_path.glob("*.pdf*")) == []
