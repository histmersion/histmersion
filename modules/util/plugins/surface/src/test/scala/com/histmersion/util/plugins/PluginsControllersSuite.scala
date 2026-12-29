package com.histmersion
package util.plugins

import api.kernel.problem.Problem as WireProblem
import api.plugins.PluginsReport
import domain.kernel.problem.{Problem, Problems}
import operations.registry.Answers
import plugin.api.{AiFailure, AiHttp, AiProvider, AiTurn, Plugin, Registry, Settings, SourceFetcher}
import util.nonempty.NonEmptyVector
import util.runtime.Live

import munit.FunSuite

final class PluginsControllersSuite extends FunSuite:
  private object Unanswering extends SourceFetcher:
    def access: SourceFetcher.Access = SourceFetcher.Access.Open
    def fetch(work: SourceFetcher.Work, context: SourceFetcher.Context): SourceFetcher.Fetched =
      SourceFetcher.Fetched.Elsewhere(Vector.empty)

  private object Silent extends AiProvider:
    def title: AiProvider.Title = AiProvider.Title("Silent")
    def turn(request: AiTurn.Request, http: AiHttp^): Either[AiFailure, AiTurn] =
      Left(AiFailure.Unset(Settings.Key("zq.key")))

  test(
    "every id named in the order, a settings block, the acquisition chain or a model chain but not installed is listed once"
  ):
    val set = PluginSet(
      plugins = Vector.empty,
      vaults = Vector.empty,
      fetchers =
        Vector(Staged.Contribution[SourceFetcher](Plugin.Info.Id("oa-core"), Registry.Id("core"), Unanswering)),
      credentials = Map.empty,
      notes = Vector(
        PluginSet.Problem.NotInstalled(Plugin.Info.Id("oa-index")),
        PluginSet.Problem.UnclaimedSettings(Plugin.Info.Id("oa-index")),
        PluginSet.Problem.UnclaimedSettings(Plugin.Info.Id("zq-old"))
      )
    )
    assertEquals(
      PluginsControllers.notInstalled(
        set,
        fetchChain = Vector(Registry.Id("core"), Registry.Id("doab")),
        modelProviders = Vector(Registry.Id("zq-gone"))
      ),
      Vector(
        PluginsReport.Named(PluginsReport.Id("doab"), Vector(PluginsReport.Where.FetchChain)),
        PluginsReport.Named(
          PluginsReport.Id("oa-index"),
          Vector(PluginsReport.Where.Order, PluginsReport.Where.Settings)
        ),
        PluginsReport.Named(PluginsReport.Id("zq-gone"), Vector(PluginsReport.Where.ModelChain)),
        PluginsReport.Named(PluginsReport.Id("zq-old"), Vector(PluginsReport.Where.Settings))
      )
    )
    assertEquals(
      PluginsControllers.notInstalled(PluginSet.empty, fetchChain = Vector.empty, modelProviders = Vector.empty),
      Vector.empty
    )

  test("an AI provider plugin lists what it provides, as every other kind does"):
    val info = Plugin.Info(Plugin.Info.Id("hello-ai"), Plugin.Info.Version("1.0.0"), Plugin.Spi.current)
    val set = PluginSet(
      plugins = Vector(PluginSet.Entry(info, PluginSet.Status.Registered)),
      vaults = Vector.empty,
      fetchers =
        Vector(Staged.Contribution[SourceFetcher](Plugin.Info.Id("hello-ai"), Registry.Id("zq-fetch"), Unanswering)),
      credentials = Map.empty,
      notes = Vector.empty,
      ai = Vector(Staged.Contribution[AiProvider](Plugin.Info.Id("hello-ai"), Registry.Id("hello-ai"), Silent))
    )
    val named = new PluginsControllers.Named:
      def fetchChain: Vector[Registry.Id] = Vector.empty
      def modelProviders: Either[Problems, Vector[Registry.Id]] = Right(Vector.empty)
    val answers = new Answers:
      def wire(problem: Problem): WireProblem = fail(problem.toString)
    val listed = PluginsControllers(Live.fixed(set), answers, named, RelinkRecord.InMemory(None)).list
      .map(_.plugins.map(_.provides))
    assertEquals(
      listed,
      Right(
        Vector(
          Vector(PluginsReport.Provides("source-fetcher:zq-fetch"), PluginsReport.Provides("ai-provider:hello-ai"))
        )
      )
    )

  private def worded: Answers = new Answers:
    def wire(problem: Problem): WireProblem =
      val named = problem match
        case RelinkRecord.Problem.Unreadable => WireProblem.Case("Unreadable")
        case _                               => WireProblem.Case("Other")
      WireProblem(WireProblem.Group("plugins"), named, WireProblem.Text("worded"))

  private def nothingNamed: PluginsControllers.Named = new PluginsControllers.Named:
    def fetchChain: Vector[Registry.Id] = Vector.empty
    def modelProviders: Either[Problems, Vector[Registry.Id]] = Right(Vector.empty)

  private def listed(record: RelinkRecord): Either[Problems, PluginsReport] =
    PluginsControllers(Live.fixed(PluginSet.empty), worded, nothingNamed, record).list

  test("the report carries the linked plugin set as the relink recorded it, sorted, with its digest"):
    val recorded = LinkedPlugins.Recorded(
      LinkedPlugins.SpiVersion(26),
      LinkedPlugins.Mode.Jvm,
      Vector(
        LinkedPlugins
          .Jar(LinkedPlugins.File("scadu.jar"), LinkedPlugins.Sha256("22"), Vector(LinkedPlugins.Id("scadu"))),
        LinkedPlugins.Jar(
          LinkedPlugins.File("oabooks.jar"),
          LinkedPlugins.Sha256("11"),
          Vector(LinkedPlugins.Id("oabooks"))
        )
      ),
      Vector(LinkedPlugins.Dependency(LinkedPlugins.File("xml.jar"), LinkedPlugins.Sha256("44"))),
      Some(LinkedPlugins.Kit("0.9.0")),
      Some(LinkedPlugins.LinkedAt("2026-12-29T10:00:00Z"))
    )
    val expected = PluginsReport.Installed(
      PluginsReport.Digest.lift.rewrapped(LinkedPlugins.of(recorded).digest),
      PluginsReport.SpiVersion(26),
      PluginsReport.Mode.Jvm,
      Vector(
        PluginsReport
          .Jar(PluginsReport.File("oabooks.jar"), PluginsReport.Sha256("11"), Vector(PluginsReport.Id("oabooks"))),
        PluginsReport
          .Jar(PluginsReport.File("scadu.jar"), PluginsReport.Sha256("22"), Vector(PluginsReport.Id("scadu")))
      ),
      Vector(PluginsReport.Dependency(PluginsReport.File("xml.jar"), PluginsReport.Sha256("44"))),
      Some(PluginsReport.Kit("0.9.0")),
      Some(PluginsReport.LinkedAt("2026-12-29T10:00:00Z"))
    )
    assertEquals(listed(RelinkRecord.InMemory(Some(recorded))).map(_.set), Right(Some(expected)))
    assertEquals(listed(RelinkRecord.InMemory(Some(recorded))).map(_.warnings), Right(Vector.empty))

  test("with no record the report has no set; an unreadable one is a warning, not a failure"):
    assertEquals(listed(RelinkRecord.InMemory(None)).map(_.set), Right(None))
    val unreadable = new RelinkRecord:
      def linked(): Either[Problems, Option[LinkedPlugins]] =
        Left(NonEmptyVector.one(RelinkRecord.Problem.Unreadable))
    assertEquals(
      listed(unreadable).map(report => (report.set, report.warnings.map(_.`case`))),
      Right((None, Vector(WireProblem.Case("Unreadable"))))
    )
