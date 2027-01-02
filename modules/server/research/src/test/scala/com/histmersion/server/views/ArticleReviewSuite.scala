package com.histmersion
package server.views

import domain.automation.subjects.{AgentRun, Approval, Goal, Item, Subject, SubjectService, SubjectState}
import domain.research.articles.{ArticleService, ResearchState, Slug}
import domain.research.articles.review.{Ledger, LedgerService, Review}
import kernel.Newtype
import server.{OracleAnswer, TestResearchComposition, TestResearchDefaults}
import util.database.SharedState
import util.runtime.Scope
import util.settings.{Access, Roles}

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite
import sttp.client4.{basicRequest, DefaultSyncBackend}
import sttp.model.{Method, Uri}
import sttp.tapir.server.netty.sync.NettySyncServer

import java.time.Instant

final class ArticleReviewSuite extends FunSuite:
  private object Moment extends Newtype[Instant, Pure]:
    def at(text: String): T = carry(Instant.parse(text))

  private def served[A](role: Roles.Name, state: SharedState[ResearchState], subjects: SubjectState)(
      work: ((Method, String, String) => String) -> A
  ): A =
    val loopback = Access.Written("127.0.0.0/8").network.getOrElse(fail("no network"))
    val composition = TestResearchComposition
      .Boot(
        "histmersion { server { port = 8000 } }",
        Vector(loopback),
        role,
        articles = ArticleService.InMemory(state),
        ledgers = LedgerService.InMemory(state),
        subjects = SubjectService.InMemory(SharedState(subjects))
      )
      .composition
    val server = NettySyncServer(composition.options)
      .host("127.0.0.1")
      .port(0)
      .addEndpoints(composition.served.toList)
    Scope.supervisedWith(composition) {
      val binding = summon[Scope].lendingWith(composition)(server.start())
      val client = DefaultSyncBackend()
      try
        work((method, path, body) =>
          val response = basicRequest
            .method(method, Uri.unsafeParse(s"http://127.0.0.1:${binding.port}$path"))
            .header("Content-Type", "application/json")
            .header("Accept", "application/json, text/event-stream")
            .body(body)
            .send(client)
          OracleAnswer(Map.empty).of(response.code.code, response.body.merge)
        )
      finally client.close()
    }

  private def text: String = """{"title":"Zz running","kind":"concept","body":"Text.\n","summary":"Text."}"""

  private def finding(id: Ledger.Finding.Id, reviewer: Ledger.Reviewer, severity: Ledger.Severity): Ledger.Finding =
    Ledger.Finding(
      id = id,
      reviewer = reviewer,
      severity = severity,
      kind = Ledger.Finding.Kind("undefined-term"),
      where = Ledger.Finding.Where("Background"),
      quote = Ledger.Finding.Quote(""),
      issue = Ledger.Finding.Issue("a critique is missing"),
      fix = Ledger.Finding.Fix(""),
      evidence = Vector.empty,
      escalated = Ledger.Escalated.Regular,
      pair = None
    )

  private def entry(found: Ledger.Finding, run: AgentRun.Id): Ledger.Entry =
    Ledger.Entry(
      finding = found,
      run = run,
      round = Ledger.Round(1),
      status = Ledger.Status.Open,
      claimed = Ledger.Claimed.Open,
      notFixed = None,
      reopened = Ledger.Entry.Reopened(0),
      closed = None,
      notFixedCount = Ledger.Entry.NotFixedCount(0),
      deferred = None
    )

  private def ledger: Ledger = Ledger(
    slug = Slug("zz_running"),
    entries = Vector(
      entry(finding(Ledger.Finding.Id("R1"), Ledger.Reviewer.Rules, Ledger.Severity.Major), AgentRun.Id("zz-run-a"))
        .modify(_.status)
        .setTo(Ledger.Status.Rejected)
        .modify(_.closed)
        .setTo(
          Some(
            Ledger.Closure(
              by = Ledger.Closure.By("fixer"),
              round = Ledger.Round(1),
              run = AgentRun.Id("zz-run-a"),
              note = Some(Ledger.Closure.Note("the record supports the sentence")),
              quote = Some(Ledger.Closure.Quote("")),
              citekey = None
            )
          )
        ),
      entry(finding(Ledger.Finding.Id("S1"), Ledger.Reviewer.Skeptic, Ledger.Severity.Major), AgentRun.Id("zz-run-b"))
    ),
    lessons = Vector.empty,
    task = None
  )

  private def subjects: SubjectState = SubjectState(
    autopilot = domain.automation.subjects.Autopilot.Switch.off,
    ingested = Vector.empty,
    items = Vector(
      Item(
        id = Item.Id(1L),
        manager = Review.manager,
        kind = Review.kind,
        target = Subject("zz_running"),
        status = Item.Status.Active,
        outcome = None,
        attempts = Item.Attempts(2),
        run = Some(AgentRun.Id("zz-run-b")),
        updated = Item.Time.lift.carried(Moment.at("2026-12-11T23:24:36.399923Z"))
      )
    ),
    steps = Vector(AgentRun.Step(AgentRun.Id("zz-run-b"), AgentRun.Step.Name("snapshot-2"))),
    runs = Vector(
      AgentRun(AgentRun.Id("zz-run-a"), AgentRun.Start.lift.carried(Moment.at("2026-10-01T10:00:00Z"))),
      AgentRun(AgentRun.Id("zz-run-b"), AgentRun.Start.lift.carried(Moment.at("2026-10-02T10:00:00Z")))
    ),
    goals = Vector(Goal(Goal.Slug("zz-goal"), Goal.Title("Zz review goal"), Goal.Status.Compiled)),
    links = Vector(Goal.Link(Goal.Slug("zz-goal"), Goal.Link.Kind.Article, Subject("zz_running"))),
    approvals =
      Vector(Approval(Approval.Id(1L), Review.Waiting.Filter.kind, Subject("zz_running"), Approval.State.open))
  )

  private def reviewed(state: SharedState[ResearchState]): Unit =
    served(TestResearchDefaults.owner, state, SubjectState.empty) { send =>
      assert(send(Method.PUT, "/api/articles/zz_running", text).startsWith("200 "))
    }
    val _ = state.updateAndGet((kept: ResearchState) => kept.modify(_.ledgers).setTo(Map(Slug("zz_running") -> ledger)))

  test("a populated review over REST: round 2 in progress, the history by run, the goal and the waiting approval"):
    val state = SharedState(ResearchState.empty)
    reviewed(state)
    served(TestResearchDefaults.researcher, state, subjects) { send =>
      val answer = send(Method.GET, "/api/articles/zz_running/review", "")
      Vector(
        "200 ",
        "\"state\" : \"in-review\"",
        "\"label\" : \"in review · round 2\"",
        "Open so far: 1 MAJOR, 0 minor. Waiting for a person: approval #1 (article-filter).",
        "\"updatedAt\" : \"TS\"",
        "\"startedAt\" : \"TS\"",
        "\"run\" : \"zz-run-a\"",
        "\"runNumber\" : 2",
        "\"outcome\" : \"rejected\"",
        "\"closedBy\" : \"fixer\"",
        "\"closedRunNumber\" : 1",
        "\"deferred\" : false",
        "\"status\" : \"compiled\""
      ).foreach(part => assert(answer.contains(part), s"$part in $answer"))
    }

  test("article_review over MCP answers the review's Markdown; an unknown article is refused as missing"):
    val state = SharedState(ResearchState.empty)
    reviewed(state)
    served(TestResearchDefaults.researcher, state, subjects) { send =>
      val tool = send(
        Method.POST,
        "/mcp",
        """{"jsonrpc":"2.0","id":2,"method":"tools/call","params":{"name":"article_review",""" +
          """"arguments":{"slug":"zz_running"}}}"""
      )
      Vector(
        "## Review of [[zz_running]]",
        "### Research goals\\n\\n- `zz-goal` (compiled) Zz review goal",
        "### Waiting for a person\\n\\n- approval #1 (article-filter)",
        "#### Run 1, round 1 (TS)",
        "- **R1** MAJOR · rules reviewer · undefined-term · Background: a critique is missing — *rejected by fixer " +
          "in run 1, round 1: the record supports the sentence*",
        "- **S1** MAJOR · skeptic · undefined-term · Background: a critique is missing — *open*"
      ).foreach(part => assert(tool.contains(part), s"$part in $tool"))
      val missing = send(Method.GET, "/api/articles/zz_nothing/review", "")
      assert(missing.startsWith("404 ") && missing.contains("Missing"), missing)
    }

  test("an old slug reviews the renamed article, its ledger moved with it"):
    val state = SharedState(ResearchState.empty)
    reviewed(state)
    served(TestResearchDefaults.owner, state, SubjectState.empty) { send =>
      assert(send(Method.POST, "/api/articles/zz_running/rename", """{"to":"zz_walking"}""").startsWith("200 "))
      val answer = send(Method.GET, "/api/articles/zz_running/review", "")
      Vector("200 ", "\"slug\" : \"zz_walking\"", "\"state\" : \"majors-open\"", "\"run\" : \"zz-run-b\"")
        .foreach(part => assert(answer.contains(part), s"$part in $answer"))
    }

  test("review reads need research.read: a reader is refused"):
    val state = SharedState(ResearchState.empty)
    reviewed(state)
    served(TestResearchDefaults.reader, state, subjects) { send =>
      assert(send(Method.GET, "/api/articles/zz_running/review", "").startsWith("403 "))
    }
