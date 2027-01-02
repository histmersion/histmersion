package com.histmersion
package server

import domain.automation.agents.{AgentDefinition, AgentGateway, LentTools, RunToken}
import domain.automation.agents.AgentTool.Contribution
import domain.automation.subjects.AgentRun
import kernel.boundary.text.Show.shown
import operations.registry.Mcp
import util.runtime.Scope
import util.settings.Access

import munit.FunSuite
import sttp.client4.{basicRequest, DefaultSyncBackend, UriContext}
import sttp.tapir.server.netty.sync.NettySyncServer

import java.time.Duration
import java.util.{HexFormat, Random}

final class AgentMcpSuite extends FunSuite:
  private def loopback: Access.Network = Access.Written("127.0.0.0/8").network.getOrElse(fail("no network"))
  private def everything: Set[Contribution.Read] = Contribution.Read.values.toSet
  private def step: AgentRun.Step = AgentRun.Step(AgentRun.Id("run-mcp"), AgentRun.Step.Name("read"))
  private def minutes: RunToken.Lifetime = RunToken.Lifetime.of(Duration.ofMinutes(5))

  private def listing: String = """{"jsonrpc":"2.0","id":1,"method":"tools/list"}"""
  private def call(tool: String, arguments: String): String =
    s"""{"jsonrpc":"2.0","id":2,"method":"tools/call","params":{"name":"$tool","arguments":$arguments}}"""

  final private case class Asked(below: Vector[String], authorization: Option[String], message: String)
  final private case class Answered(status: Int, body: String)

  final private class Server(networks: Vector[Access.Network]):
    val composition: ResearchComposition =
      TestResearchComposition(TestResearchDefaults.bundled, networks, TestResearchDefaults.owner)
    private val replayed = Random(TestResearchDefaults.runTokenSeed)

    def issued(definition: AgentDefinition.Name, reads: Set[Contribution.Read]): String =
      val _ = composition.runTokens.issued(definition, step, reads, minutes)
      "hmrt_" + Vector.fill(4)(HexFormat.of().toHexDigits(replayed.nextLong())).mkString

    def sent(asked: Vector[Asked]): Vector[Answered] =
      val options = composition.options
      val registry: AgentRegistry^ = composition.agentRegistryWith(None)
      val gated = composition.registry.gatedMcp(
        LentTools(AgentGateway(composition.runTokens, registry.contributions)),
        Mcp.About(
          name = composition.info.name.shown,
          version = composition.info.version.shown,
          path = Vector("mcp", "agent")
        ),
        () => composition.mcpLimits.current
      )
      val served = composition
        .servedWith(
          rest = composition.endpoints,
          offered = composition.tools,
          pages = gated +: composition.articleRoutes.endpoints.toVector
        )
        .toList
      Scope.supervised {
        val server = NettySyncServer(options).host("127.0.0.1").port(0)
        val binding = summon[Scope].lending(server.addEndpoints(served).start())
        val backend = DefaultSyncBackend()
        try
          asked.map { one =>
            val request = basicRequest
              .post(uri"http://127.0.0.1:${binding.port}".withWholePath(("/mcp/agent" +: one.below).mkString("/")))
              .header("Content-Type", "application/json")
              .header("Accept", "application/json, text/event-stream")
              .body(one.message)
            val answer =
              one.authorization.fold(request)(header => request.header("Authorization", header)).send(backend)
            Answered(answer.code.code, answer.body.fold(identity, identity))
          }
        finally backend.close()
      }

  private def names(body: String): Vector[String] =
    """"name":"([a-z_]+)"""".r.findAllMatchIn(body).flatMap(found => Option(found.group(1))).toVector

  private def unanswered(answer: Answered): Boolean = !answer.body.contains("\"result\":{\"content\"")

  test("tools/list on /mcp/agent and /mcp/agent/<agent> holds exactly the token's definition's tools, in its order"):
    val server = Server(Vector(loopback))
    val asked = AgentDefinition.bundled.flatMap { definition =>
      val bearer = Some(s"Bearer ${server.issued(definition.name, everything)}")
      Vector(Asked(Vector.empty, bearer, listing), Asked(Vector(definition.name.shown), bearer, listing))
    }
    val answered = server.sent(asked)
    AgentDefinition.bundled.zipWithIndex.foreach { (definition, at) =>
      Vector(answered(2 * at), answered(2 * at + 1)).foreach { answer =>
        assertEquals(answer.status, 200, answer.body)
        assertEquals(names(answer.body), definition.tools.map(_.shown), definition.name.shown)
      }
    }

  test("a tool the agent holds answers its operation's Markdown; one it does not hold is unknown to its server"):
    val server = Server(Vector(loopback))
    val bearer = Some(s"Bearer ${server.issued(AgentDefinition.Probe.name, everything)}")
    val answered = server.sent(
      Vector(
        Asked(Vector.empty, bearer, call(tool = "get_source", arguments = """{"citekey":"zz_absent"}""")),
        Asked(Vector.empty, bearer, call(tool = "search", arguments = """{"query":"dragon"}"""))
      )
    )
    assertEquals(answered(0).status, 200, answered(0).body)
    assert(!unanswered(answered(0)), answered(0).body)
    assert(
      Vector("Unauthenticated", "NotOffered", "Withheld").forall(refusal => !answered(0).body.contains(refusal)),
      answered(0).body
    )
    assert(unanswered(answered(1)), answered(1).body)

  test("tools whose reads the token was not issued are neither listed nor answered"):
    val server = Server(Vector(loopback))
    val bearer = Some(s"Bearer ${server.issued(AgentDefinition.ArticleFixer.name, Set(Contribution.Read.Library))}")
    val answered = server.sent(
      Vector(
        Asked(Vector.empty, bearer, listing),
        Asked(Vector.empty, bearer, call(tool = "check_edits", arguments = """{"slug":"zz_absent"}"""))
      )
    )
    assertEquals(names(answered(0).body), Vector("get_source", "passages", "neighbors", "search", "query"))
    assert(unanswered(answered(1)), answered(1).body)

  test("no token, an API key, a forged token, another agent's path, a deeper path: refused before any tool"):
    val server = Server(Vector(loopback))
    val bearer = Some(s"Bearer ${server.issued(AgentDefinition.Probe.name, everything)}")
    val answered = server.sent(
      Vector(
        Asked(Vector.empty, None, listing),
        Asked(Vector.empty, Some("Bearer sesame"), listing),
        Asked(Vector.empty, Some("Bearer hmrt_0000"), listing),
        Asked(Vector("article-fixer"), bearer, listing),
        Asked(Vector("probe", "more"), bearer, listing)
      )
    )
    assertEquals(answered.map(_.status), Vector(403, 403, 403, 403, 404))
    Vector(0, 1, 2).foreach(at => assert(answered(at).body.contains("\"Unauthenticated\""), answered(at).body))
    assert(answered(3).body.contains("\"OtherAgent\""), answered(3).body)
    assert(answered(4).body.contains("\"Unrouted\""), answered(4).body)

  test("a revoked step's token lends nothing"):
    val server = Server(Vector(loopback))
    val bearer = Some(s"Bearer ${server.issued(AgentDefinition.Probe.name, everything)}")
    val before = server.sent(Vector(Asked(Vector.empty, bearer, listing)))
    server.composition.runTokens.revoked(step)
    val after = server.sent(Vector(Asked(Vector.empty, bearer, listing)))
    assertEquals(before.map(_.status), Vector(200))
    assertEquals(after.map(_.status), Vector(403))

  test("a network no setting lists is refused even with a live run token"):
    val server = Server(Vector.empty)
    val bearer = Some(s"Bearer ${server.issued(AgentDefinition.Probe.name, everything)}")
    val answered = server.sent(Vector(Asked(Vector.empty, bearer, listing)))
    assertEquals(answered.map(_.status), Vector(403))
    assert(answered(0).body.contains("\"RefusedNetwork\""), answered(0).body)
