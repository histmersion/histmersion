package com.histmersion.util.plugins

import com.histmersion.plugin.api.{Plugin, Registry, SourceFetcher}
import munit.FunSuite

final class FetchOrderSuite extends FunSuite:
  private def registered(ids: String*): Vector[Staged.Contribution[String]] =
    ids.toVector.map(id => Staged.Contribution(Plugin.Info.Id("zq"), Registry.Id.of(id), id))

  private def ids(names: String*): Vector[Registry.Id] = names.toVector.map(Registry.Id.of)

  test("the chain's fetchers first, in its order; the other registered ones after, as registered"):
    val order = FetchOrder.of(registered("archive-org", "unpaywall", "core", "arxiv"), ids("core", "archive-org"))
    assertEquals(order.steps.map(_.id.plain), Vector("core", "archive-org", "unpaywall", "arxiv"))
    assertEquals(order.unregistered, Vector.empty)

  test("a fetcher the chain names twice runs once; one it names that is not registered is reported"):
    val order = FetchOrder.of(registered("core", "arxiv"), ids("arxiv", "pmc", "arxiv", "landing"))
    assertEquals(order.steps.map(_.id.plain), Vector("arxiv", "core"))
    assertEquals(order.unregistered, ids("pmc", "landing"))

  test("the legal gate: open and subscription always run; unauthorised only when allowed and not legal-only"):
    val table = for
      access <- SourceFetcher.Access.values.toList
      path <- FetchOrder.Path.values.toList
      allowance <- FetchOrder.Unauthorised.values.toList
    yield (access, path, allowance) -> FetchOrder.gate(access, path, allowance)
    val running = table.collect { case ((access, path, allowance), FetchOrder.Gate.Asked) => (access, path, allowance) }
    assertEquals(
      running.filter(_._1 == SourceFetcher.Access.Unauthorised),
      List((SourceFetcher.Access.Unauthorised, FetchOrder.Path.AnyAllowed, FetchOrder.Unauthorised.Allowed))
    )
    assertEquals(running.count(_._1 != SourceFetcher.Access.Unauthorised), 8)
