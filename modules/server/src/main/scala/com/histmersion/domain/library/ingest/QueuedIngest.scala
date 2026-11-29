package com.histmersion
package domain.library.ingest
import com.histmersion.util.problem.{Problem, Problems}

import com.histmersion.domain.library.sources.SourceService

import hearth.kindlings.optics.syntax.*
import com.histmersion.api.library.Ingest
import com.histmersion.domain.library.Citekey
import com.histmersion.api.library.Title
import com.histmersion.api.library.AuthorName
import com.histmersion.api.catalogue.Year
import com.histmersion.api.library.Doi
import com.histmersion.util.jobs.Job
import com.histmersion.util.database.WritePermit
import com.histmersion.domain.Creator
import com.histmersion.lint.{tolerated, LintRule}

@tolerated(LintRule.Layer, "pending G7 (separate types per layer)")
final class QueuedIngest(ingest: IngestControllers, sources: SourceService, spooled: FetchedCopy => Option[Upload])
    extends IngestJobs:

  private val skeleton = SkeletonIngest(sources)

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def enqueue(
      copy: Option[FetchedCopy],
      citekey: Citekey,
      meta: IngestMeta
  )(using WritePermit)(using Creator.New): Either[Problems, IngestOutcome] =
    for
      base <- skeleton.enqueue(None, citekey, meta)
      out <- copy match
        case None =>
          Right(
            base
              .modify(_.detail)
              .setTo(
                IngestOutcome.Detail(
                  s"${if base.created.created then "created" else "updated"} source from metadata — " +
                    "no file was acquired, so there is nothing to convert"
                )
              )
          )
        case Some(file) => convert(file, citekey, meta, base)
    yield out

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  @tolerated(LintRule.G47Fqn, "pending G47 (no FQN noise)")
  private def convert(
      file: FetchedCopy,
      citekey: Citekey,
      meta: IngestMeta,
      base: IngestOutcome
  )(using Creator.New): Either[Problems, IngestOutcome] =
    val upload =
      spooled(file).getOrElse(Upload.inline(Upload.Name(file.key.name.value), Upload.Bytes(Array.emptyByteArray)))
    ingest
      .ingest(
        Ingest.Params(
          citekey = com.histmersion.api.library.Citekey(citekey.value),
          filename = Some(Ingest.Params.Filename(file.key.name.value)),
          force = Ingest.Params.Force.Force,
          title = Some(meta.title).filter(_.value.nonEmpty).map(t => Title(t.value)),
          authors = meta.authors.map(a => a.asAuthorName),
          year = meta.year.map(y => Year(y.value.toLong)),
          doi = meta.doi.map(d => Doi(d.value))
        ),
        upload
      )
      .left
      .map(e => e.problems)
      .map(a =>
        base
          .modify(_.jobId)
          .setTo(Some(Job.Id.assume(a.jobId.value)))
          .modify(_.detail)
          .setTo(
            IngestOutcome.Detail(
              s"${if base.created.created then "created" else "updated"} source from metadata; " +
                s"queued OCR job ${a.jobId} for ${file.where} — poll `job_status`"
            )
          )
      )
