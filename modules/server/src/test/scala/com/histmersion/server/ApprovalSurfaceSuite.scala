package com.histmersion
package server

import api.automation.approvals.Approval as Wire
import api.automation.approvals.ApprovalOperations
import api.kernel.operation.{Catalogue, Command, Surface}
import domain.automation.approvals.{ApprovalService, DecisionState}
import domain.automation.subjects.{Approval, OpenWork, Subject}
import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.library.Citekey
import domain.library.sources.Source
import kernel.boundary.text.Show.shown
import operations.registry.ToolInput
import util.runtime.Scope
import util.settings.Access

import com.github.plokhotnyuk.jsoniter_scala.core.readFromString
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import munit.FunSuite
import sttp.client4.{basicRequest, DefaultSyncBackend, UriContext}
import sttp.tapir.server.netty.sync.NettySyncServer

import scala.io.Source as TextSource

final class ApprovalSurfaceSuite extends FunSuite:
  private def loopback: Access.Network = Access.Written("127.0.0.0/8").network.getOrElse(fail("no network"))

  test("approval query, bulk input and complete page schemas match their generated snapshots"):
    Vector(
      "approval-query-schema.json" -> ToolInput.of(summon[KindlingsSchema[Wire.Query]].schema),
      "approval-bulk-schema.json" -> ToolInput.of(summon[KindlingsSchema[Wire.Bulk]].schema),
      "approval-page-schema.json" -> ToolInput.of(summon[KindlingsSchema[Wire.Page]].schema)
    ).foreach { (name, schema) =>
      val source = TextSource.fromResource(s"contract/$name")
      try assertNoDiff(schema.shown + "\n", source.mkString)
      finally source.close()
    }

  test("the approval contract snapshot pins paths, commands and permissions on all three surfaces"):
    val actual = ApprovalOperations.operations
      .map { case Catalogue.Declared(declared) =>
        val operation = ApprovalOperations.operation(declared)
        val command = ApprovalOperations.command(declared)
        assertEquals(operation.surfaces.offered.toSet, Set(Surface.Rest, Surface.Mcp, Surface.Cli))
        val path = command.path
          .map(segment =>
            segment.role match
              case Command.Segment.Role.Fixed   => segment.text.shown
              case Command.Segment.Role.Capture => s"{${segment.text.shown}}"
          )
          .mkString("/", "/", "")
        Vector(
          operation.id.shown,
          Command.sent(command.method).method,
          path,
          command.words.map(_.shown).mkString(" "),
          command.permission.shown
        ).mkString("\t")
      }
      .mkString("\n")
    val source = TextSource.fromResource("contract/approvals.tsv")
    try assertNoDiff(actual, source.mkString.trim)
    finally source.close()

  test("composition registers each approval command, entitlement, MCP tool and REST route once"):
    val composition = TestComposition(LibraryOracleServer.bundled, Vector.empty, TestComposition.owner).composition
    ApprovalOperations.operations.foreach { case Catalogue.Declared(declared) =>
      val operation = ApprovalOperations.operation(declared)
      val command = ApprovalOperations.command(declared)
      assertEquals(composition.listing.commands.count(_.words == command.words), 1)
      assertEquals(composition.tools.count(_.name == operation.id), 1)
      assertEquals(composition.documented.count(_.showShort == operation.endpoint.showShort), 1)
    }
    ApprovalOperations.requirements.foreach(requirement =>
      assertEquals(
        composition.requirements.all.count(found =>
          found.id == requirement.id && found.permission == requirement.permission
        ),
        1
      )
    )

  test("REST and MCP decide the same stored approvals through the owner's effect"):
    val composition = TestComposition(LibraryOracleServer.bundled, Vector(loopback), TestComposition.owner).composition
    given Creator = ApprovalServiceContract.creator
    val _ = composition.sources
      .put(Citekey("zzapproval"), ApprovalEffectsContract.source, summon[Creator])(using
        Granted.LibraryWrite(Principal.Local)
      )
      .fold(problems => fail(problems.toString), identity)
    def open(): ApprovalService.Record = composition.approvals
      .open(
        ApprovalService.Proposed(
          Approval.Kind("status-change"),
          Subject("zzapproval"),
          None,
          None,
          ApprovalEffectsContract.proposed,
          ApprovalService.Details(
            citekey = Some(Subject("zzapproval")),
            status = Some(OpenWork.Text("debunked")),
            current = None,
            edgeKind = None,
            target = None
          )
        )
      )
      .fold(problems => fail(problems.toString), identity)
    val row = open()
    Scope.supervisedWith(composition) {
      val binding = summon[Scope].lendingWith(composition)(
        NettySyncServer(composition.options).host("127.0.0.1").port(0).addEndpoints(composition.served.toList).start()
      )
      val backend = DefaultSyncBackend()
      try
        val list = basicRequest.get(uri"http://127.0.0.1:${binding.port}/api/agents/approvals").send(backend)
        assertEquals(list.code.code, 200)
        assert(list.body.fold(identity, identity).contains("\"state\":\"open\""))
        val page = readFromString[Wire.Page](list.body.fold(identity, identity))
        assert(Wire.markdown(page).shown.contains("zzapproval"))
        val invalidState =
          basicRequest.get(uri"http://127.0.0.1:${binding.port}/api/agents/approvals?state=unknown").send(backend)
        assertEquals(invalidState.code.code, 400)
        val invalidLimit =
          basicRequest.get(uri"http://127.0.0.1:${binding.port}/api/agents/approvals?limit=0").send(backend)
        assertEquals(invalidLimit.code.code, 400)
        val unknownField = basicRequest
          .post(uri"http://127.0.0.1:${binding.port}/api/agents/approvals/${row.id.shown}/approve")
          .contentType("application/json")
          .body("""{"unexpected":1}""")
          .send(backend)
        assertEquals(unknownField.code.code, 400)
        assert(unknownField.body.fold(identity, identity).contains("unexpected"))
        assertEquals(
          composition.approvals.found(row.id).map(_.state),
          Right(DecisionState.Open)
        )
        val preview = basicRequest
          .post(uri"http://127.0.0.1:${binding.port}/api/agents/approvals/decide")
          .contentType("application/json")
          .body("""{"decision":"reject","kind":"status-change","dryRun":true}""")
          .send(backend)
        assertEquals(preview.code.code, 200, preview.body.toString)
        assert(preview.body.fold(identity, identity).contains("\"matched\":1"))
        val approved = basicRequest
          .post(uri"http://127.0.0.1:${binding.port}/api/agents/approvals/${row.id.shown}/approve")
          .contentType("application/json")
          .body("{}")
          .send(backend)
        assertEquals(approved.code.code, 200, approved.body.toString)
        assert(approved.body.fold(identity, identity).contains("\"state\":\"approved\""))
        assertEquals(composition.sources.get(Citekey("zzapproval")).map(_.status), Right(Source.Status.Debunked))
        val conflict = basicRequest
          .post(uri"http://127.0.0.1:${binding.port}/api/agents/approvals/${row.id.shown}/reject")
          .contentType("application/json")
          .body("{}")
          .send(backend)
        assertEquals(conflict.code.code, 409)
        val next = open()
        val rejected = basicRequest
          .post(uri"http://127.0.0.1:${binding.port}/mcp")
          .contentType("application/json")
          .body(
            s"""{"jsonrpc":"2.0","id":1,"method":"tools/call","params":{"name":"decide_approval","arguments":{"id":${next.id.shown},"decision":"reject","body":{}}}}"""
          )
          .send(backend)
        assertEquals(rejected.code.code, 200)
        assert(rejected.body.fold(identity, identity).contains("rejected"), rejected.body.toString)
        val digest = basicRequest.get(uri"http://127.0.0.1:${binding.port}/api/agents/approvals/digest").send(backend)
        assertEquals(digest.code.code, 200)
        assert(digest.body.fold(identity, identity).contains("\"total\":0"))
      finally backend.close()
    }
