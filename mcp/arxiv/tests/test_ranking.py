from datetime import datetime, timedelta, timezone

from arxiv_mcp.ranking import rank_papers
from tests.support import make_paper

NOW = datetime(2026, 12, 20, 12, 0, tzinfo=timezone.utc)


def test_title_topic_beats_abstract_only_match():
    title_match = make_paper("1", title="Ternary quantization for speech", abstract="Nothing about methods.", published=NOW)
    abstract_match = make_paper("2", title="Speech systems", abstract="We use ternary quantization here.", published=NOW)

    ranked, filtered = rank_papers([abstract_match, title_match], topics=["ternary quantization"], now=NOW)

    assert filtered == 0
    assert [paper.arxiv_id for paper in ranked] == ["1", "2"]
    assert ranked[0].score > ranked[1].score
    assert ranked[0].matched_topics == ["ternary quantization"]


def test_excluded_theme_filters_paper_and_counts_it():
    good = make_paper("good", title="Ternary quantization", abstract="On-device speech.", published=NOW)
    survey = make_paper("survey", title="A survey of quantization", abstract="Overview.", published=NOW)

    ranked, filtered = rank_papers([good, survey], topics=["quantization"], exclude_themes=["survey"], now=NOW)

    assert filtered == 1
    assert [paper.arxiv_id for paper in ranked] == ["good"]


def test_author_category_and_recency_influence_score():
    preferred_author = make_paper("author", title="Diffusion sampling", abstract="", authors=("Ivan Petrov",), categories=("cs.CV",), published=NOW)
    preferred_category = make_paper("category", title="Diffusion sampling", abstract="", authors=("Maria Ivanova",), categories=("cs.LG",), published=NOW)
    recent = make_paper("recent", title="Diffusion sampling", abstract="", authors=("Maria Ivanova",), categories=("cs.CV",), published=NOW - timedelta(days=1))
    old = make_paper("old", title="Diffusion sampling", abstract="", authors=("Maria Ivanova",), categories=("cs.CV",), published=NOW - timedelta(days=40))

    ranked, _ = rank_papers(
        [old, preferred_author, preferred_category, recent],
        categories=["cs.LG"],
        authors=["Petrov"],
        now=NOW,
    )

    ids = [paper.arxiv_id for paper in ranked]
    assert ids[0] == "author"
    assert ids[1] == "category"
    assert ids[2] == "recent"
    assert ids[3] == "old"
    assert ranked[0].matched_authors == ["Ivan Petrov"]
    assert ranked[2].recency_days == 1.0
    assert ranked[2].score > ranked[3].score


def test_deterministic_tie_break_by_id():
    a = make_paper("b", title="Ternary quantization", abstract="", authors=(), categories=(), published=NOW)
    b = make_paper("a", title="Ternary quantization", abstract="", authors=(), categories=(), published=NOW)

    ranked, _ = rank_papers([a, b], topics=["quantization"], now=NOW)

    assert [paper.arxiv_id for paper in ranked] == ["a", "b"]


def test_matching_is_case_and_whitespace_insensitive():
    paper = make_paper("x", title="Ternary   QUANTIZATION for speech", abstract="", authors=(), categories=(), published=NOW)
    ranked, _ = rank_papers([paper], topics=["ternary quantization"], now=NOW)
    assert ranked[0].matched_topics == ["ternary quantization"]
