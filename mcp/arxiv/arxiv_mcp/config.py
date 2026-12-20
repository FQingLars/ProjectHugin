from __future__ import annotations

import os
from dataclasses import dataclass
from pathlib import Path

DEFAULT_API_URL = "https://export.arxiv.org/api/query"
DEFAULT_PDF_BASE_URL = "https://arxiv.org/pdf"
DEFAULT_DOWNLOAD_DIR = Path.home() / "Hugin" / "arxiv"
DEFAULT_USER_AGENT = "Hugin-ArxivMCP/0.1 (+https://github.com/FQingLars/ProjectHugin)"


@dataclass(frozen=True)
class Settings:
    api_url: str = DEFAULT_API_URL
    pdf_base_url: str = DEFAULT_PDF_BASE_URL
    download_dir: Path = DEFAULT_DOWNLOAD_DIR
    request_timeout: float = 30.0
    user_agent: str = DEFAULT_USER_AGENT
    max_fetch: int = 100

    @classmethod
    def from_env(cls) -> "Settings":
        download_dir = Path(os.environ.get("ARXIV_DOWNLOAD_DIR", str(DEFAULT_DOWNLOAD_DIR))).expanduser()
        return cls(
            api_url=os.environ.get("ARXIV_API_URL", DEFAULT_API_URL),
            pdf_base_url=os.environ.get("ARXIV_PDF_BASE_URL", DEFAULT_PDF_BASE_URL).rstrip("/"),
            download_dir=download_dir,
            request_timeout=float(os.environ.get("ARXIV_REQUEST_TIMEOUT", "30")),
            user_agent=os.environ.get("ARXIV_USER_AGENT", DEFAULT_USER_AGENT),
            max_fetch=int(os.environ.get("ARXIV_MAX_FETCH", "100")),
        )
