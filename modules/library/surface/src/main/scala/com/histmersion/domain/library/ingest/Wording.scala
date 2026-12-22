package com.histmersion
package domain.library.ingest

import api.kernel.problem.Problem as WireProblem
import kernel.Newtype
import kernel.boundary.text.Show.shown

import io.github.iltotore.iron.constraint.any.Pure

object Wording:
  def problem(problem: Ingest.Problem): WireProblem = problem match
    case Ingest.Problem.Empty               => entry(WireProblem.Case("Empty"), Line.of("the upload is empty"))
    case Ingest.Problem.NoOriginal(citekey) =>
      entry(
        WireProblem.Case("NoOriginal"),
        Line.of(
          s"'${citekey.shown}': no original stored — the server keeps uploads in its spool directory (converter.spool-dir); re-run `histmersion ingest <file> --citekey <citekey> --force`"
        )
      )
    case Ingest.Problem.TooLarge(size, limit) =>
      entry(WireProblem.Case("TooLarge"), Line.of(s"the upload is ${size.shown} bytes; the limit is ${limit.shown}"))
    case Ingest.Problem.Duplicate(sha256, holder) =>
      entry(
        WireProblem.Case("Duplicate"),
        Line.of(
          s"this file (sha256 ${sha256.shown.take(12)}…) is already stored as '${holder.shown}' — pass force to ingest it again under a different citekey"
        )
      )
    case Ingest.Problem.MissingItem(item) =>
      entry(WireProblem.Case("MissingItem"), Line.of(s"no queue item id '${item.shown}'"))
    case Ingest.Problem.WrongItem(item, state, wanted) =>
      entry(
        WireProblem.Case("WrongItem"),
        Line.of(s"queue item id '${item.shown}' is ${state.shown}; this needs ${wanted.shown}")
      )
    case Ingest.Problem.NoCorpus =>
      entry(
        WireProblem.Case("NoCorpus"),
        Line.of("the server has no corpus folder: set histmersion.corpus.dir (HISTMERSION_CORPUS_DIR), or send base64")
      )
    case Ingest.Problem.OutsideCorpus =>
      entry(WireProblem.Case("OutsideCorpus"), Line.of("the path is not a file inside the server's corpus folder"))
    case Ingest.Problem.Unrecoverable(job) =>
      entry(WireProblem.Case("Unrecoverable"), Line.of(s"ingest job '${job.shown}' has no complete recovery context"))
    case Ingest.Problem.WrongPrincipal =>
      entry(WireProblem.Case("WrongPrincipal"), Line.of("the ingest was prepared by a different principal"))

  def original(problem: Originals.Problem): WireProblem = problem match
    case Originals.Problem.Missing(citekey) =>
      entry(
        WireProblem.Case("NoOriginal"),
        Line.of(
          s"'${citekey.shown}': no original stored — the server keeps uploads in its spool directory (converter.spool-dir); pass the file yourself (--file)"
        )
      )
    case Originals.Problem.InvalidName(_) =>
      entry(WireProblem.Case("InvalidName"), Line.of("the original has no valid storage name"))
    case Originals.Problem.Unmounted =>
      entry(WireProblem.Case("Unavailable"), Line.of("the originals store is not mounted"))

  def request(problem: Controllers.Problem): WireProblem = problem match
    case Controllers.Problem.Missing(field) =>
      entry(WireProblem.Case("Missing"), Line.of(s"the upload needs ${word(field)}"))
    case Controllers.Problem.Malformed(field) =>
      entry(WireProblem.Case("Malformed"), Line.of(s"the upload's ${word(field)} cannot be read"))
    case Controllers.Problem.Repeated =>
      entry(WireProblem.Case("Repeated"), Line.of("an upload part was supplied more than once"))
    case Controllers.Problem.Ambiguous =>
      entry(WireProblem.Case("Ambiguous"), Line.of("give either path or base64, not both"))

  private def word(field: Controllers.Problem.Field): String = field match
    case Controllers.Problem.Field.Citekey     => "citekey"
    case Controllers.Problem.Field.File        => "file"
    case Controllers.Problem.Field.Base64      => "base64"
    case Controllers.Problem.Field.Quality     => "quality"
    case Controllers.Problem.Field.Force       => "force"
    case Controllers.Problem.Field.AcquireItem => "acquireItem"

  private def entry(problemCase: WireProblem.Case, line: Line): WireProblem =
    WireProblem(WireProblem.Group("ingest"), problemCase, WireProblem.Text.lift.carried(line))

  private type Line = Line.T
  private object Line extends Newtype[String, Pure]:
    private[Wording] def of(text: String): Line = carry(text)
