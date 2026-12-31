package com.histmersion
package server

import plugin.api.{Plugin, Processes, Registry, Settings, SourceFetcher}
import util.http.Url
import util.nonempty.NonEmptyVector
import util.plugins.{Grants, PluginSet, Staged}
import util.plugins.guard.Guarded

import munit.FunSuite

final class PluginInventorySuite extends FunSuite:
  private def described(id: String): Plugin.Info =
    Plugin.Info(Plugin.Info.Id.of(id), Plugin.Info.Version("1.0"), Plugin.Spi.current)

  private def plugin(id: String): Plugin = new Plugin:
    def info: Plugin.Info = described(id)
    def register(settings: Settings, context: Plugin.Context^): Either[Plugin.Failure, Unit] = Right(())

  private def found(id: String, ownership: Staged.Ownership): Guarded.Found =
    Guarded.Found(plugin(id), described(id), ownership)

  private def fetcher: SourceFetcher = new SourceFetcher:
    def access: SourceFetcher.Access = SourceFetcher.Access.Open
    def fetch(work: SourceFetcher.Work, context: SourceFetcher.Context^): SourceFetcher.Fetched^{this, context} =
      SourceFetcher.Fetched.Miss(SourceFetcher.Absence.NotHeld, Plugin.Failure.NotFound)

  private def id(text: String): Plugin.Info.Id = Plugin.Info.Id.of(text)

  private val grants = Grants(
    hosts = Vector(Url.Host("example.org"), Url.Host("www.example.org")),
    roots = Vector.empty,
    tools = Vector(Processes.Tool("calibredb")),
    extensions = Vector(Grants.Extension.SourceFetchers),
    endpoints = Vector(Settings.Key("base-url"))
  )

  private def testJar: Option[String] = PluginInventory.jar(found("hello", Staged.Ownership.External))

  test("a plugin names the jar it was loaded from by its file name, which the relink matches to the plugins folder"):
    assert(testJar.exists(name => name.endsWith(".jar") && !name.contains('/')), testJar.toString)

  test("only the user's plugins are described, each with its state, grants and contributions"):
    val discovered = Guarded.Discovered(
      getClass.getClassLoader,
      Vector(found("hello", Staged.Ownership.External), found("arxiv", Staged.Ownership.Host)),
      Vector.empty
    )
    val set = PluginSet(
      Vector(
        PluginSet.Entry(discovered.found.head.info, PluginSet.Status.Registered),
        PluginSet.Entry(discovered.found(1).info, PluginSet.Status.Registered)
      ),
      Vector.empty,
      Vector(Staged.Contribution(id("hello"), Registry.Id("hello"), fetcher)),
      Map.empty,
      Vector.empty
    )
    assertEquals(
      PluginInventory.rows(discovered, set, info => Right(if info.id == id("hello") then grants else Grants.none)),
      Vector(s"plugin\thello\t1.0\t${Plugin.Spi.current.plain.toString}\tregistered\t") ++
        testJar.toVector.map(name => s"jar\thello\t$name") ++ Vector(
          "grant\thello\thosts\texample.org,www.example.org",
          "grant\thello\tendpoints\tbase-url",
          "grant\thello\ttools\tcalibredb",
          "grant\thello\tregistries\tsource-fetchers",
          "provides\thello\tsource-fetcher\thello",
          "bundled\t1",
          s"spi\t${Plugin.Spi.current.plain.toString}"
        )
    )

  test("a plugin the lineup refused is refused; one that failed to register failed; one never admitted failed"):
    val refused = PluginSet.Status.Failed(
      NonEmptyVector.one(PluginSet.Problem.OtherSpi(id("old"), built = Plugin.Spi(1), host = Plugin.Spi.current))
    )
    val failed =
      PluginSet.Status.Failed(NonEmptyVector.one(PluginSet.Problem.UnknownSetting(id("x"), Settings.Key("k"))))
    assertEquals(PluginInventory.judged(Some(refused))._1, PluginInventory.State.Refused)
    assertEquals(PluginInventory.judged(Some(failed))._1, PluginInventory.State.Failed)
    assertEquals(PluginInventory.judged(Some(PluginSet.Status.Disabled)), (PluginInventory.State.Disabled, ""))
    assertEquals(PluginInventory.judged(None), (PluginInventory.State.Failed, "not admitted"))
    assert(!PluginInventory.judged(Some(failed))._2.contains('\t'))

  test("a plugin whose grants await approval names the host's digest in a row of its own"):
    val digest = Grants.Digest("abababababababababababababababababababababababababababababababab")
    val discovered =
      Guarded.Discovered(getClass.getClassLoader, Vector(found("own", Staged.Ownership.External)), Vector.empty)
    val waiting = PluginSet.Status.Failed(NonEmptyVector.one(PluginSet.Problem.Unapproved(id("own"), digest)))
    val set = PluginSet(
      Vector(PluginSet.Entry(discovered.found.head.info, waiting)),
      Vector.empty,
      Vector.empty,
      Map.empty,
      Vector.empty
    )
    assertEquals(
      PluginInventory.rows(discovered, set, _ => Right(grants)).take(3 + testJar.size),
      Vector(s"plugin\town\t1.0\t${Plugin.Spi.current.plain.toString}\tfailed\tUnapproved(own,${"ab" * 32})") ++
        testJar.toVector.map(name => s"jar\town\t$name") ++ Vector(
          "grant\town\thosts\texample.org,www.example.org",
          "grant\town\tendpoints\tbase-url"
        )
    )
    assert(PluginInventory.rows(discovered, set, _ => Right(grants)).contains(s"approval\town\t${"ab" * 32}"))
    assertEquals(PluginInventory.awaiting(id("own"), Some(PluginSet.Status.Registered)), Vector.empty)
    assertEquals(PluginInventory.awaiting(id("other"), Some(waiting)), Vector.empty)

  test("a field never breaks the table: tabs and line breaks become spaces"):
    val discovered =
      Guarded.Discovered(getClass.getClassLoader, Vector(found("odd", Staged.Ownership.External)), Vector.empty)
    val set = PluginSet(
      Vector(PluginSet.Entry(discovered.found.head.info, PluginSet.Status.Registered)),
      Vector.empty,
      Vector.empty,
      Map.empty,
      Vector.empty
    )
    val rows = PluginInventory.rows(
      discovered,
      set,
      _ => Right(Grants(Vector(Url.Host("a\tb")), Vector.empty, Vector.empty, Vector.empty))
    )
    assert(rows.forall(row => !row.contains('\n')))
    assert(rows.contains("grant\todd\thosts\ta b"))
    assertEquals(PluginInventory.text(Vector("a", "b")), "a\nb\n")
