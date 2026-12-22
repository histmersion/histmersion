package com.histmersion
package api.automation.goals

import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.Strict.given

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import sttp.tapir.Schema.annotations.{description, encodedName}

@encodedName("PlanAnswer")
final case class PlanAnswer(
    @description("How the plan covers the goal, in two or three sentences") rationale: Goal.Plan.Text,
    @description("Narrower goals that split this one; empty if it needs none") subGoals: Vector[PlanAnswer.SubGoal],
    @description("Literature search queries (plain words) that find the works the goal needs") queries: Vector[
      Goal.Plan.Text
    ],
    @description("Specific works to read or acquire, by DOI — only DOIs you are sure of") works: Vector[PlanAnswer.Work]
) derives KindlingsJsonValueCodec,
      KindlingsSchema

object PlanAnswer:
  @encodedName("SubGoalAnswer")
  final case class SubGoal(
      @description("A new, lower-case slug for the sub-goal (letters, digits, '-', '_')") slug: Goal.Slug,
      @description("What the sub-goal is about, in a short phrase") title: Goal.Plan.Text,
      @description("What it should establish, in one or two sentences; null if obvious") notes: Option[Goal.Plan.Text],
      @description("Tags from the corpus vocabulary (facets), not new ones") tags: Vector[Goal.Plan.Text]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  @encodedName("WorkAnswer")
  final case class Work(
      @description("The work's DOI (10.xxxx/…), exactly; never invent one") doi: Goal.Plan.Text,
      @description("Why this work matters for the goal, in one sentence") why: Goal.Plan.Text
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema
