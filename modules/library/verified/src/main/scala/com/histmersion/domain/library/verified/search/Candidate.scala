package com.histmersion.domain.library.verified.search

import stainless.collection.List
import stainless.lang.Option

final case class Candidate(
    wordHits: List[Token],
    titleHits: List[Token],
    tags: List[Token],
    authorHits: List[Token],
    placeHits: List[Token],
    topics: List[Token],
    status: Token,
    year: Option[Moment],
    periods: List[Interval],
    boxHits: List[Token]
)
