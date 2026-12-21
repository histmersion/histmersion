package com.histmersion
package domain.automation.models

import domain.kernel.problem.Problems
import util.nonempty.NonEmptyVector

import munit.FunSuite

import java.util.concurrent.atomic.AtomicInteger

final class ModelProgressSuite extends FunSuite:
  private def ref: ModelRef = ModelRef(ModelRef.Provider("scripted"), ModelRef.Model("m"))
  private def request: ModelTurn.Request = ModelTurn.Request(
    ToolLoop.System("s"),
    Vector.empty,
    Vector.empty,
    Answer.Shape(Answer.Schema("{}"), None),
    ToolLoop.MaxTokens(16),
    iteration = ToolLoop.Iteration(1),
    maxIterations = ToolLoop.Iteration(2)
  )

  private def progress(beats: AtomicInteger): ModelClient.Progress = new ModelClient.Progress:
    def beat(): Unit =
      val _ = beats.incrementAndGet()

  test("an observed turn beats before the call and after its answer"):
    val beats = AtomicInteger()
    val expected = ModelTurn(None, Vector.empty, ModelTurn.Stop.EndTurn, None, ModelTurn.ServedBy("m"))
    val client = new ModelClient:
      def ref: ModelRef = ModelProgressSuite.this.ref
      def features: Set[ModelClient.Feature] = Set.empty
      def turn(asked: ModelTurn.Request): Either[Problems, ModelTurn] =
        assertEquals(asked, request)
        assertEquals(beats.get(), 1)
        Right(expected)
    assertEquals(client.observing(progress(beats)).turn(request), Right(expected))
    assertEquals(beats.get(), 2)

  test("observing a whole-step client retains that capability and reports returned refusals"):
    val beats = AtomicInteger()
    val refused: Problems = NonEmptyVector.one(ModelClients.Problem.Unknown(ref, Vector.empty))
    val client = new StepClient:
      def ref: ModelRef = ModelProgressSuite.this.ref
      def features: Set[ModelClient.Feature] = Set.empty
      def turn(asked: ModelTurn.Request): Either[Problems, ModelTurn] =
        val _ = asked
        Left(refused)
      def step(asked: ModelStep.Request): Either[Problems, ModelStep.Ran] =
        val _ = asked
        assertEquals(beats.get(), 1)
        Left(refused)
    val observed: StepClient = client.observing(progress(beats))
    assertEquals(
      observed.step(
        ModelStep.Request(
          request.system,
          Message.Text("p"),
          Vector.empty,
          request.answer,
          request.maxTokens,
          request.maxIterations,
          ModelStep(None, Vector.empty, Vector.empty, None, None)
        )
      ),
      Left(refused)
    )
    assertEquals(beats.get(), 2)
