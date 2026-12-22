package com.histmersion
package domain.research.stored

import domain.automation.agents.{Checkpoint, RunSteps}
import domain.automation.subjects.{Approval, Goal, OpenWork, Subject}
import domain.library.Citekey
import domain.research.articles.Slug
import kernel.Newtype
import util.jobs.RunJobs

import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

final class ProposeCheckpointsSuite extends FunSuite:
  private val codecs = ProposeCheckpoints.codecs

  private object Typed extends Newtype[String, Pure]:
    def output(document: String): Checkpoint.Output = Checkpoint.Output.lift.carried(carry(document))

  private def read[A](codec: RunSteps.Codec[A], document: String): A =
    codec.read(Typed.output(document)).fold(feedback => fail(s"master's checkpoint did not read: $feedback"), identity)

  private def again[A](codec: RunSteps.Codec[A], value: A): Unit =
    assertEquals(codec.read(codec.write(value)), Right(value))

  private def filter(topic: String): String =
    s"""{"to":null,"from":null,"tags":[],"query":null,"places":[],"status":[],"topics":["$topic"],"authors":[],""" +
      """"extraQueries":[]}"""

  private def load: String =
    """{"slug":"zq-area","title":"Tin","notes":"some notes","tags":["zqtag"],"regions":[],"periodStart":-1600,""" +
      s""""periodEnd":-1100,"articles":[{"slug":"zq-tin","title":"Tin","filter":${filter("zqtin")},""" +
      """"cited":["zq2019_tin"]},{"slug":"zq-old","title":"Old","filter":null,"cited":[]}],"queries":["tin trade"],""" +
      """"topics":["zqtin"],"tags0":["zqtag"]}"""

  private def propose: String =
    """{"goal":"zq-area","rationale":"the walls","articles":[{"slug":"zq-walls","title":"About walls",""" +
      s""""kind":"region","filter":${filter(
          "zqwall"
        )},"why":"new","hits":3,"overlap":0.25,"overlapWith":"zq-tin"}],""" +
      """"dropped":[{"group":"Content","case":"Proposal","data":{"at":"'zq-x'","rule":"SlugFree"},""" +
      """"text":"'zq-x': the slug is taken"},{"group":"Run","case":"Halted","data":{"cause":"plan-quota"},""" +
      """"text":"halted"},"an old plain reason"]}"""

  test("master's load reads: the area, its articles with and without a filter, its queries and vocabulary"):
    val loaded = read(codecs.loaded, load)
    assertEquals(loaded.slug, Goal.Slug("zq-area"))
    assertEquals(loaded.articles.map(_.slug), Vector(Slug("zq-tin"), Slug("zq-old")))
    assertEquals(loaded.articles.map(_.filter.isDefined), Vector(true, false))
    assertEquals(loaded.articles.head.cited, Vector(Citekey("zq2019_tin")))
    assertEquals(loaded.queries, Vector(OpenWork.Text("tin trade")))
    assertEquals(loaded.vocabulary, Vector(OpenWork.Text("zqtag")))
    assert(loaded.periodStart.isDefined)
    again(codecs.loaded, loaded)

  test("master's plan reads: its articles, and its dropped reasons as objects or plain text, with their actor"):
    val plan = read(codecs.plan, propose)
    assertEquals(plan.articles.map(_.slug), Vector(Subject("zq-walls")))
    assertEquals(plan.articles.map(_.overlapWith), Vector(Some(Subject("zq-tin"))))
    assertEquals(
      plan.articles.flatMap(_.filter.topics),
      Vector(OpenWork.Text("zqwall"))
    )
    assertEquals(
      plan.dropped.map(issue => (issue.kind, issue.actor)),
      Vector(
        OpenWork.Text("Proposal") -> OpenWork.Actor.Owner,
        OpenWork.Text("Halted") -> OpenWork.Actor.Agents,
        OpenWork.Text("Text") -> OpenWork.Actor.Owner
      )
    )
    again(codecs.plan, plan)

  test("master's record and close read; another shape is refused"):
    val recorded = read(codecs.recorded, """{"approval":3638,"line":"approval 3638 waits for a person"}""")
    assertEquals(recorded.approval, Some(Approval.Id(3638L)))
    again(codecs.recorded, recorded)
    assertEquals(
      read(
        codecs.recorded,
        """{"line":"nothing survived the checks; no approval was opened","approval":null}"""
      ).approval,
      None
    )
    assert(codecs.plan.read(Typed.output("""{"goal":"zq","rationale":"r","articles":[],"dropped":[1]}""")).isLeft)
    assert(codecs.loaded.read(Typed.output("null")).isLeft)
    assertEquals(
      read(codecs.closed, "\"propose-articles zq-area: done\""),
      RunJobs.Progress("propose-articles zq-area: done")
    )
