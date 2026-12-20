import pytest

from arxiv_mcp.query import build_search_query


def test_builds_categories_topics_authors_and_exclusions():
    query = build_search_query(
        categories=["cs.LG", "cs.CL"],
        topics=["ternary quantization"],
        authors=["Petrov"],
        exclude_themes=["survey", "adversarial"],
    )
    assert query == (
        '(cat:cs.LG OR cat:cs.CL) AND (all:"ternary quantization") '
        'AND (au:"Petrov") ANDNOT (all:"survey" OR all:"adversarial")'
    )


def test_single_group_without_exclusions():
    assert build_search_query(topics=["quantization"]) == '(all:"quantization")'
    assert build_search_query(categories=["cs"]) == "(cat:cs)"


def test_cleans_quotes_control_characters_and_whitespace():
    query = build_search_query(topics=['  bad "quote"\nnext\tterm  '])
    assert query == '(all:"bad quote next term")'


def test_rejects_missing_filters_and_invalid_values():
    with pytest.raises(ValueError):
        build_search_query(categories=[], topics=[], authors=[])
    with pytest.raises(ValueError):
        build_search_query(categories=["not a category!"])
    with pytest.raises(ValueError):
        build_search_query(topics=["   "])
    with pytest.raises(ValueError):
        build_search_query(topics=["x" * 201])
