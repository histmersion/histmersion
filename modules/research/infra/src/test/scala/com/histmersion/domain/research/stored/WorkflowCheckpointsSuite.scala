package com.histmersion
package domain.research.stored

import domain.automation.agents.{Checkpoint, RunSteps}
import domain.automation.subjects.Approval
import domain.library.Citekey
import domain.research.articles.{Article, Slug}
import domain.research.workflows.{FilterInference, InferFilter}

import munit.FunSuite

final class WorkflowCheckpointsSuite extends FunSuite:
  private val codecs = WorkflowCheckpoints.inferFilter
  private def again[A](codec: RunSteps.Codec[A], value: A): Either[RunSteps.Feedback, A] =
    codec.read(codec.write(value))

  private def filter: Article.Filter = Article.Filter(
    query = Some(Article.Filter.Query("walls")),
    topics = Vector(Article.Filter.Topic("fortification")),
    tags = Vector(Article.Tag("bronze-age")),
    status = Vector.empty,
    places = Vector.empty,
    authors = Vector.empty,
    from = None,
    to = None,
    extraQueries = Vector(Article.Filter.Query("towers"))
  )

  test("every infer-filter checkpoint reads back as it was written"):
    val loaded = InferFilter.Loaded(
      slug = Slug("zq-walls"),
      title = Article.Title("The walls"),
      kind = Article.Kind.Word("concept"),
      summary = Some(Article.Summary("Walls")),
      tags = Vector(Article.Tag("bronze-age")),
      recorded = InferFilter.Recorded.Missing,
      cited = Vector(Citekey("zqa")),
      citedLines = Vector(InferFilter.Text("[[zqa]] — A")),
      excerpt = InferFilter.Text("The walls"),
      topics = Vector(InferFilter.Text("fortification")),
      vocabulary = Vector(InferFilter.Text("bronze-age"))
    )
    assertEquals(again(codecs.loaded, loaded), Right(loaded))
    val answer = FilterInference.Answer(
      FilterInference.Rationale("why"),
      Some(Article.Filter.Query("walls")),
      Vector.empty,
      Vector.empty,
      Vector.empty
    )
    assertEquals(again(codecs.answer, answer), Right(answer))
    val proposal = FilterInference.Proposal(
      slug = Slug("zq-walls"),
      filter = filter,
      rationale = FilterInference.Rationale("why"),
      total = FilterInference.Count(4),
      cited = FilterInference.Count(2),
      citedIn = FilterInference.Count(1),
      missed = Vector(Citekey("zqb")),
      sample = Vector(Citekey("zqc"))
    )
    val inferred = FilterInference.Inferred(Some(proposal), Vector.empty)
    assertEquals(again(codecs.inferred, inferred), Right(inferred))
    val nothing = FilterInference.Inferred(None, Vector(FilterInference.Reason("too broad")))
    assertEquals(again(codecs.inferred, nothing), Right(nothing))
    val proposed =
      InferFilter.Proposed(Some(Approval.Id(3L)), InferFilter.Applied.Waiting, InferFilter.Outcome("waits"))
    assertEquals(again(codecs.proposed, proposed), Right(proposed))

  test("a null or corrupt checkpoint is refused, never read as an empty step"):
    assert(codecs.loaded.read(Checkpoint.Output("null")).isLeft)
    assert(codecs.inferred.read(Checkpoint.Output("{\"proposal\":")).isLeft)
    assert(codecs.proposed.read(Checkpoint.Output("{}")).isLeft)
