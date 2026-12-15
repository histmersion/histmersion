package com.histmersion
package domain.media.imports

import api.kernel.problem.Problem as WireProblem
import kernel.Newtype
import kernel.boundary.text.Show.shown

import io.github.iltotore.iron.constraint.any.Pure

object ImportWording:
  def request(problem: ImportsControllers.Problem): WireProblem = problem match
    case ImportsControllers.Problem.InvalidPlugin =>
      entry(WireProblem.Case("InvalidPlugin"), Line.of("the registered collection has an invalid plugin identity"))
    case ImportsControllers.Problem.BothTargets =>
      entry(WireProblem.Case("BothTargets"), Line.of("name a place or an event, not both"))
    case ImportsControllers.Problem.DryJob =>
      entry(WireProblem.Case("DryJob"), Line.of("a dry run answers at once: POST /api/media/import"))
    case ImportsControllers.Problem.BulkApply =>
      entry(
        WireProblem.Case("BulkApply"),
        Line.of(
          "an import over many places/events is a job: POST /api/media/import/job (`histmersion media import wikidata` starts and follows it)"
        )
      )

  def provider(problem: ImportProvider.Problem): WireProblem = problem match
    case ImportProvider.Problem.Unknown(provider, available) =>
      entry(
        WireProblem.Case("UnknownProvider"),
        Line.of(
          s"unknown media provider '${provider.shown}' (one of: ${available.map(_.shown).mkString(", ")}; `histmersion media providers` lists them)"
        )
      )
    case ImportProvider.Problem.Unavailable(provider) =>
      entry(
        WireProblem.Case("UnavailableProvider"),
        Line.of(
          s"media provider '${provider.shown}' is not registered; media providers lists the available collections"
        )
      )

  def job(problem: MediaJobRunner.Problem): WireProblem = problem match
    case MediaJobRunner.Problem.Busy => entry(WireProblem.Case("Busy"), Line.of("a media import is already running"))

  def target(problem: ImportTarget.Problem): WireProblem = problem match
    case ImportTarget.Problem.Missing(target) =>
      entry(WireProblem.Case("MissingTarget"), Line.of(s"no ${target.word} '${target.key.shown}'"))
    case ImportTarget.Problem.Incompatible(target, _) =>
      entry(
        WireProblem.Case("IncompatibleTarget"),
        Line.of(s"this collection does not import pictures for ${target.word}")
      )
    case ImportTarget.Problem.NoWikidata(target) =>
      entry(WireProblem.Case("NoWikidata"), Line.of(s"${target.word} '${target.key.shown}' has no Wikidata item"))
    case ImportTarget.Problem.MissingCarried(target, scheme) =>
      entry(
        WireProblem.Case("MissingCarriedId"),
        Line.of(s"${target.word} '${target.key.shown}' carries no ${scheme.shown} id")
      )

  private def entry(kind: WireProblem.Case, line: Line): WireProblem =
    WireProblem(WireProblem.Group("media"), kind, WireProblem.Text.lift.carried(line))
  private type Line = Line.T
  private object Line extends Newtype[String, Pure]:
    private[ImportWording] def of(text: String): T = carry(text)
