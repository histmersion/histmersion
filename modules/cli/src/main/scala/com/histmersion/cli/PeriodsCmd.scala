package com.histmersion
package cli
import com.histmersion.util.problem.{Legacy, Problem}

import com.histmersion.api.{Api, Dataset}
import com.histmersion.api.catalogue.Period
import com.histmersion.api.instance.CorpusCounts.Periods as PeriodsApi
import com.histmersion.config.*

import java.nio.file.{Files, Path}
import com.histmersion.api.catalogue.PeriodsMarkdown
import com.histmersion.util.console.Console
import com.histmersion.lint.{atBoundary, BoundaryKind}
import com.histmersion.lint.{tolerated, LintRule}

@atBoundary(BoundaryKind.CliArgs, "parses `histmersion periods` arguments")
object PeriodsCmd:

  enum Command extends Cli.Command:
    case Search(q: Option[String], region: Option[String], from: Option[Long], to: Option[Long])
    case Show(id: String)
    @tolerated(LintRule.BooleanParam, "pending ADR 0027 (a state is an enum, not a Boolean)")
    case Seed(file: Option[String], replace: Boolean)
    case Import(file: String, cols: List[String], dataset: Dataset)
    case Fetch(source: String, cols: List[String])
    @tolerated(LintRule.BooleanParam, "pending ADR 0027 (a state is an enum, not a Boolean)")
    case Init(fetch: Boolean, following: Cli.Following)

    def run(c: Client)(using Console): Either[Cli.Error, Unit] = Perform(c)(this)

  final private[cli] class Perform(c: Client)(using console: Console):
    @tolerated(LintRule.G45Boundary, "pending G45 (boundaries lift type classes instead of hand .value)")
    @tolerated(LintRule.G60FromString, "pending G60 (problems built from cases, not text)")
    def apply(cmd: Command): Either[Cli.Error, Unit] =
      cmd match
        case Command.Search(q, region, from, to) =>
          c.periods(
            q.map(_.trim).filter(_.nonEmpty).map(PeriodsApi.Source(_)),
            region.map(PeriodsApi.Collection(_)),
            from.map(Api.PlacesGeoQuery.From(_)),
            to.map(Api.PlacesGeoQuery.To(_))
          ).map(ps => Cli.out.println(PeriodsMarkdown.list(ps.toVector)))
        case Command.Show(id) =>
          c.period(Period.Id(id)).map(d => Cli.out.println(PeriodsMarkdown.detail(d)))
        case Command.Seed(file, replace) =>
          val r = file.map(Path.of(_)) match
            case None               => c.seedPeriods((if replace then Api.Overwrite.Overwrite else Api.Overwrite.Keep))
            case Some(_) if replace =>
              Left(
                Cli.Error(
                  Problem.Unclassified(Legacy.Text("--replace applies to the bundled seed, not to --file"))
                )
              )
            case Some(f) if !Files.isRegularFile(f) =>
              Left(Cli.Error(Problem.Unclassified(Legacy.Text(s"no such file: $f"))))
            case Some(f) => c.importPeriods(Nil, PeriodsApi.Name(Files.readString(f)), Dataset.Seed)
          r.map(x => Cli.out.println(PeriodsMarkdown.imported(x)))
        case Command.Import(file, cols, dataset) =>
          val f = Path.of(file)
          if !Files.isRegularFile(f) then Left(Cli.Error(Problem.Unclassified(Legacy.Text(s"no such file: $file"))))
          else
            c.importPeriods(cols.map(PeriodsApi.Source(_)), PeriodsApi.Name(Files.readString(f)), dataset)
              .map(x => Cli.out.println(PeriodsMarkdown.imported(x)))
        case Command.Fetch(source, cols) =>
          c.fetchPeriods(PeriodsApi.Source(source), cols.map(PeriodsApi.Collection(_)))
            .map(r => Cli.out.println(PeriodsMarkdown.imported(r)))
        case Command.Init(fetch, following) =>
          c.init((if fetch then Api.Fetching.Fetch else Api.Fetching.BundledOnly)).flatMap { j =>
            Cli.out.println(s"init job `${j.id}` started (`histmersion jobs` lists it)")
            following.follow(IngestCmd.pollJob(c, j.id, 0))
          }
