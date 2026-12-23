package com.histmersion
package domain.automation.stored

import domain.automation.subjects.{Approval, OpenWork, Proposal, Subject}

import munit.FunSuite

final class PlanDroppedShapeSuite extends FunSuite:
  private def plan(dropped: String): String =
    s"""{"goal": "zz-goal", "rationale": "two articles cover the goal", "articles": [{"slug": "zz-article",
       |"title": "A synthetic article", "kind": "overview", "filter": {"query": null, "topics": ["volcanism"],
       |"tags": [], "status": [], "places": [], "authors": [], "from": null, "to": null, "extraQueries": []},
       |"why": "nothing covers it", "hits": 12, "overlap": 0.25, "overlapWith": null}],
       |"dropped": [$dropped]}""".stripMargin

  test("N1: master's plain-string dropped entry is refused by the strict reader, never read leniently"):
    assertEquals(
      AdditionalProposal.read(Approval.Kind("article-plan"), plan(""""zz-other: a near duplicate"""")),
      None
    )

  test("N1: the entry V118 writes reads back as a Content/Text issue the person owns, beside an answered one"):
    val read = AdditionalProposal.read(
      Approval.Kind("article-plan"),
      plan(
        """{"group": "Content", "case": "Text", "text": "zz-other: a near duplicate", "data": null},
          |{"group": "Content", "case": "Answer", "text": "zz-article was proposed twice", "data": null}""".stripMargin
      )
    )
    read match
      case Some(Proposal.Articles(planned)) =>
        assertEquals(planned.articles.map(_.slug), Vector(Subject("zz-article")))
        assertEquals(
          planned.dropped,
          Vector(
            OpenWork.Issue(
              OpenWork.Text("Content"),
              OpenWork.Text("Text"),
              OpenWork.Text("zz-other: a near duplicate"),
              OpenWork.Actor.Owner
            ),
            OpenWork.Issue(
              OpenWork.Text("Content"),
              OpenWork.Text("Answer"),
              OpenWork.Text("zz-article was proposed twice"),
              OpenWork.Actor.Owner
            )
          )
        )
      case Some(_) | None => fail("the rewritten plan did not read as an article plan")
