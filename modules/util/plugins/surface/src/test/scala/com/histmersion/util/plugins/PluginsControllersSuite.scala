package com.histmersion
package util.plugins

import api.kernel.problem.Problem as WireProblem
import api.plugins.PluginsReport
import domain.kernel.problem.{Problem, Problems}
import operations.registry.Answers
import plugin.api.{AiFailure, AiHttp, AiProvider, AiTurn, Plugin, Registry, Settings, SourceFetcher}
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
    val listed = PluginsControllers(Live.fixed(set), answers, named).list.map(_.plugins.map(_.provides))
    assertEquals(
      listed,
      Right(
        Vector(
          Vector(PluginsReport.Provides("source-fetcher:zq-fetch"), PluginsReport.Provides("ai-provider:hello-ai"))
        )
      )
    )
