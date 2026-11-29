package com.histmersion
package api.library
import com.histmersion.util.nonempty.NonEmptyVector

import com.histmersion.api.given
import com.histmersion.util.problem.Problem

import com.histmersion.util.json.JsonCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import sttp.tapir.Schema
import com.histmersion.api.json.NewtypeCodecs.given
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{tolerated, LintRule}

@tolerated(LintRule.Prefix, "pending G9 (namespaces, not prefixes)")
@tolerated(LintRule.G9Prefix, "pending G9 (namespaces, not prefixes)")
final case class CollectionImported(
    citekey: Citekey,
    id: CollectionImported.Id,
    title: Title,
    relinkedFrom: Option[CollectionImported.RelinkedFrom],
    file: CollectionImported.File,
    source: Source.WithFindings,
    cover: Option[CollectionCover],
    job: Option[Ingest.Accepted],
    jobProblems: Option[NonEmptyVector[Problem]] = None,
    jobErrorCode: Option[CollectionImported.JobErrorCode] = None
) derives JsonCodec,
      KindlingsSchema,
      api.json.Schema

object CollectionImported:
  export CollectionImportRequest.Id
  type RelinkedFrom = RelinkedFrom.T
  object RelinkedFrom extends Newtype[String, Pure]:
    given Display[T] = Display(_.value)
  type File = File.T
  object File extends Newtype[String, Pure]:
    given Display[T] = Display(_.value)
  type JobErrorCode = JobErrorCode.T
  object JobErrorCode extends Newtype[String, Pure]
