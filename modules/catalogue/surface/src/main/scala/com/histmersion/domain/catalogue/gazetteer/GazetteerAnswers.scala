package com.histmersion.domain.catalogue.gazetteer

import com.histmersion.api.kernel.problem.Problem as WireProblem
import com.histmersion.domain.kernel.problem.{Problem as KernelProblem, Problems}
import com.histmersion.util.jobs.Job
import com.histmersion.util.nonempty.NonEmptyVector

object GazetteerAnswers:
  def wire(problem: KernelProblem): WireProblem =
    val entry = entryOf(problem)
    WireProblem(
      group = WireProblem.Group.lift.carried(entry.group),
      `case` = WireProblem.Case.lift.carried(entry.`case`),
      text = WireProblem.Text.lift.carried(entry.text)
    )

  def entries(problems: Problems): NonEmptyVector[Job.Entry] = problems.map(entryOf)

  def entryOf(problem: KernelProblem): Job.Entry = problem match
    case problem: GazetteerService.Problem => gazetteerEntry(problem)
    case problem: GazetteerLoader.Problem  => loaderEntry(problem)
    case other                             =>
      Job.Entry(
        group = Job.Entry.Group.lift.carried(RawText.lifted("server")),
        `case` = Job.Entry.Case.lift.carried(RawText.lifted("Unclassified")),
        text = Job.Entry.Text.lift.carried(RawText.lifted(other.toString))
      )

  private def gazetteerEntry(problem: GazetteerService.Problem): Job.Entry =
    def entry(caseName: String, text: String): Job.Entry =
      Job.Entry(
        group = Job.Entry.Group.lift.carried(RawText.lifted("gazetteer")),
        `case` = Job.Entry.Case.lift.carried(RawText.lifted(caseName)),
        text = Job.Entry.Text.lift.carried(RawText.lifted(text))
      )
    import GazetteerService.Problem as P
    problem match
      case P.UnknownSource(unknown, available) =>
        entry(
          caseName = "UnknownSource",
          text =
            s"unknown gazetteer source ${P.Text.rawOf(unknown)} (available: ${available.map(a => P.Text.rawOf(a)).mkString(", ")})"
        )
      case P.ExtractMissing(source, version, file, at, sha256, bytes, setting, env) =>
        entry(
          caseName = "ExtractMissing",
          text = s"${Gazetteer.SourceInfo.Key.rawOf(source)} ${Gazetteer.LoadCounts.Version.rawOf(version)}: " +
            s"${Gazetteer.Extract.File.rawOf(file)} is not at ${Gazetteer.Files.Where.rawOf(at)}, and its pin has no download url " +
            s"(the extracts are not hosted). Put the file there — sha256 ${Gazetteer.Extract.Sha256.rawOf(sha256)}, " +
            s"${Gazetteer.Count.rawOf(bytes)} B — copied from another install or rebuilt with db/gazetteer/build.py " +
            s"(db/gazetteer/README.md); the folder is ${P.Text.rawOf(setting)} (${P.Text.rawOf(env)}; by default the XDG cache " +
            s"directory, $$XDG_CACHE_HOME/histmersion/gazetteer or ~/.cache/histmersion/gazetteer). Then run the load again."
        )
      case P.MalformedManifest(at, damage) =>
        entry(caseName = "MalformedManifest", text = s"${Gazetteer.Files.Where.rawOf(at)}: ${P.Text.rawOf(damage)}")
      case P.UnreadablePath(at, damage) =>
        entry(caseName = "UnreadablePath", text = s"${Gazetteer.Files.Where.rawOf(at)}: ${P.Text.rawOf(damage)}")
      case P.FetchRefused(url, at) =>
        entry(
          caseName = "FetchRefused",
          text =
            s"${Gazetteer.Extract.Url.rawOf(url)} is outside the granted hosts; the extract was not fetched (it would be put at ${Gazetteer.Files.Where.rawOf(at)})"
        )
      case P.FetchFailed(url, at, damage) =>
        entry(
          caseName = "FetchFailed",
          text =
            s"${Gazetteer.Extract.Url.rawOf(url)}: ${P.Text.rawOf(damage)} (the file would be at ${Gazetteer.Files.Where.rawOf(at)})"
        )

  private def loaderEntry(problem: GazetteerLoader.Problem): Job.Entry =
    val (caseName, text) = problem match
      case GazetteerLoader.Problem.Unreadable(where, damage) =>
        (
          "Unreadable",
          s"${GazetteerLoader.Problem.Where.rawOf(where)}: ${GazetteerLoader.Problem.Damage.rawOf(damage)}"
        )
      case GazetteerLoader.Problem.Missing(field, where) =>
        (
          "Missing",
          s"${GazetteerLoader.Problem.Field.rawOf(field)} is required (${GazetteerLoader.Problem.Where.rawOf(where)})"
        )
      case GazetteerLoader.Problem.NotFeatures(where) =>
        ("NotFeatures", s"${GazetteerLoader.Problem.Where.rawOf(where)} names no features")
    Job.Entry(
      group = Job.Entry.Group.lift.carried(RawText.lifted("gazetteer")),
      `case` = Job.Entry.Case.lift.carried(RawText.lifted(caseName)),
      text = Job.Entry.Text.lift.carried(RawText.lifted(text))
    )
