package com.histmersion
package server

import domain.automation.agents.{ApprovalCheckpoint, RunOptionsParser}
import domain.automation.approvals.{ApprovalService, StoredProposals}
import domain.automation.autopilot.{ArticlePlanCheck, ArticlePublishCheck, AutopilotPolicy, Ruling}
import domain.automation.subjects.{Approval, Subject}
import domain.kernel.creator.Creator
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import domain.research.workflows.{AreaPlanner, AutopilotFacts, ResearchStorage}
import operations.grant.{Authorizer, Grant}
import util.jobs.RunJobs
import util.runtime.Live

import munit.FunSuite

trait AutopilotFactsContract extends FunSuite:
  protected def withWorld[A](use: ResearchWorkflowContract.World => A): A

  private given Creator = Creator.unrecorded

  private def ok[A](found: Either[Problems, A]): A = ResearchWorkflowContract.value(found)

  private def facts(world: ResearchWorkflowContract.World): AutopilotFacts =
    val authorizer = Authorizer(new Authorizer.Policy:
      def permits(principal: Principal): Set[Grant.Name] =
        if principal == Principal.Local then Grant.all.map(_.name).toSet else Set.empty)
    AutopilotFacts(
      StoredProposals(),
      world.storage.runs,
      world.storage.journal,
      ResearchStorage.compileArticle(ApprovalCheckpoint.codec),
      RunOptionsParser,
      AreaPlanner.Site(world.articles, world.search, authorizer),
      Live.fixed(AutopilotFacts.Least(plan = AutopilotPolicy.Count(3), publish = AutopilotPolicy.Count(2)))
    )

  private def opened(world: ResearchWorkflowContract.World, kind: Approval.Kind): ApprovalService.Record =
    ok(world.approvals.snapshot).find(_.proposed.kind == kind).getOrElse(fail("no open approval of its kind"))

  test("autopilot facts: a proposed plan's slugs are free and its filters reach the sources as the corpus is now"):
    withWorld { world =>
      ProposeWorkflowContract.seed(world)
      val _ = ProposeWorkflowContract.Rig(world, Vector(ProposeWorkflowContract.mixed)).started(RunJobs.Dry.No)
      val plan = opened(world, Approval.Kind("article-plan"))
      val check = ok(facts(world).plan(plan)).getOrElse(fail("the plan is readable"))
      assertEquals(
        check,
        ArticlePlanCheck(
          Vector(
            ArticlePlanCheck
              .Article(Ruling.Slug("zq-walls"), ArticlePlanCheck.Availability.Free, AutopilotPolicy.Count(3))
          ),
          AutopilotPolicy.Count(3)
        )
      )
      assert(check.verdict(today = AutopilotPolicy.Count(0), cap = AutopilotPolicy.Count(6)) match
        case Ruling.Approve(_)                  => true
        case Ruling.Reject(_) | Ruling.Leave(_) => false)
      assertEquals(ok(facts(world).publish(plan)), None)
    }

  test("autopilot facts: an approval whose proposal cannot be read is refused, never read as passing"):
    withWorld { world =>
      val loose = ok(
        world.approvals.open(
          ApprovalService.Proposed(
            Approval.Kind("article-plan"),
            Subject("zq-area"),
            None,
            None,
            ApprovalService.Payload("{}")
          )
        )
      )
      assert(facts(world).plan(loose).isLeft)
      assert(facts(world).publish(loose).isLeft)
    }

  test("autopilot facts: a draft is read from its run's checkpoints, and its slug is taken once written"):
    withWorld { world =>
      CompileWorkflowContract.seed(world)
      val rig = CompileWorkflowContract.Rig(
        world,
        CompileWorkflowContract.Scripted(
          extract = Vector(CompileWorkflowContract.tinClaim, CompileWorkflowContract.wreckClaim),
          draft = Vector(CompileWorkflowContract.drafted(CompileWorkflowContract.created))
        )
      )
      val (run, _) = rig.started(CompileWorkflowContract.createParams, RunJobs.Dry.No, goal = true)
      val draft = opened(world, Approval.Kind("article-publish"))
      val before = ok(facts(world).publish(draft)).getOrElse(fail("the draft is readable"))
      assertEquals(before.name, Ruling.Slug("zq-tin"))
      assertEquals(before.change, ArticlePublishCheck.Change.Create)
      assertEquals(before.filter, ArticlePublishCheck.Filter.Recorded)
      assert(before.hits.nonEmpty, before.toString)
      assertEquals(before.cited, AutopilotPolicy.Count(2))
      assertEquals(before.problems, Vector.empty)
      assertEquals(before.slug, ArticlePlanCheck.Availability.Free)
      assertEquals(before.least, AutopilotPolicy.Count(2))
      assertEquals(ok(facts(world).plan(draft)), None)
      val _ = rig.decided(run, draft.id, ApprovalService.Decision.Approve)
      val after = ok(facts(world).publish(draft)).getOrElse(fail("the draft stays readable"))
      assertEquals(after.slug, ArticlePlanCheck.Availability.Taken)
      assert(after.verdict(today = AutopilotPolicy.Count(0), cap = AutopilotPolicy.Count(10)) match
        case Ruling.Reject(_)                    => true
        case Ruling.Approve(_) | Ruling.Leave(_) => false)
    }
