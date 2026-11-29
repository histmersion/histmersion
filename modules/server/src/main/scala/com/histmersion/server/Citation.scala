package com.histmersion
package server

import com.histmersion.config.*
import com.histmersion.domain.*
import com.histmersion.api.library.Source
import com.histmersion.api.research.Article
import com.histmersion.domain.library.Edge
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{movesTo, FeaturePlace}

@movesTo(FeaturePlace.ResearchArticles)
enum Citation:
  case ToSource(ref: Source.Ref, kind: Citation.ToSource.Kind)

  case ToArticle(ref: Article.Ref, kind: Option[Citation.ToArticle.Kind])

  case Unresolved(id: Citation.Unresolved.Id, kind: Citation.Unresolved.Kind)

object Citation:
  object ToSource:
    export Edge.Kind.Wire as Kind
  object ToArticle:
    export Edge.Kind.Wire as Kind
  object Unresolved:
    type Id = Id.T
    object Id extends Newtype[String, Pure]
    export Edge.Kind.Wire as Kind
