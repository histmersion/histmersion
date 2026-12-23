package com.histmersion
package domain.automation.models

import domain.kernel.problem.Problems
import util.database.SharedState
import util.nonempty.NonEmptyVector

import munit.FunSuite

final class ModelClientProgressSuite extends FunSuite:
  private def ref = ModelRef(ModelRef.Provider("local"), ModelRef.Model("progress"))
  private def refused: Problems = NonEmptyVector.one(Spending.Problem.Unconfigured)
  private def shape = Answer.Shape(Answer.Schema("{\"type\":\"integer\"}"), None)
  private def turn = ModelTurn.Request(
    system = ToolLoop.System("system"),
    messages = Vector(Message.User(Message.Text("question"))),
    tools = Vector.empty,
    answer = shape,
    maxTokens = ToolLoop.MaxTokens(512),
    iteration = ToolLoop.Iteration(1),
    maxIterations = ToolLoop.Iteration(3)
  )
  private def step = ModelStep.Request(
    system = ToolLoop.System("system"),
    prompt = Message.Text("question"),
    offered = Vector.empty,
    answer = shape,
    maxTokens = ToolLoop.MaxTokens(512),
    maxIterations = ToolLoop.Iteration(3),
    step = ModelStep(None, Vector.empty, Vector.empty, None, None)
  )

  final private class Progress extends ModelClient.Progress:
    val cycles: SharedState[Vector[ModelClient.Cycle]] = SharedState(Vector.empty)
    val beats: SharedState[Int] = SharedState(0)
    def beat(): Unit =
      val _ = beats.updateAndGet(_ + 1)
    override def measured[A](cycle: ModelClient.Cycle)(work: => A): A =
      val _ = cycles.updateAndGet(_ :+ cycle)
      work

  test("a plain observer measures the actual turn and retains provider refusal and heartbeats"):
    val calls = SharedState(0)
    val reference = ref
    val problems = refused
    val client = new ModelClient:
      def ref: ModelRef = reference
      def features: Set[ModelClient.Feature] = Set(ModelClient.Feature.Tools)
      def turn(request: ModelTurn.Request): Either[Problems, ModelTurn] =
        val _ = calls.updateAndGet(_ + 1)
        Left(problems)
    val progress = Progress()
    val observed = client.observing(progress)
    assertEquals(observed.ref, ref)
    assertEquals(observed.features, client.features)
    assertEquals(observed.turn(turn), Left(refused))
    assertEquals(calls.get(), 1)
    assertEquals(progress.cycles.get(), Vector(ModelClient.Cycle.Turn))
    assertEquals(progress.beats.get(), 2)

  test("a whole-step observer retains its client type and measures both execution entry points"):
    val calls = SharedState(Vector.empty[ModelClient.Cycle])
    val reference = ref
    val problems = refused
    val client = new StepClient:
      def ref: ModelRef = reference
      def features: Set[ModelClient.Feature] = Set(ModelClient.Feature.IterationMarkers)
      def turn(request: ModelTurn.Request): Either[Problems, ModelTurn] =
        val _ = calls.updateAndGet(_ :+ ModelClient.Cycle.Turn)
        Left(problems)
      def step(request: ModelStep.Request): Either[Problems, ModelStep.Ran] =
        val _ = calls.updateAndGet(_ :+ ModelClient.Cycle.Step)
        Left(problems)
    val progress = Progress()
    val observed: StepClient = client.observing(progress)
    assertEquals(observed.ref, ref)
    assertEquals(observed.features, client.features)
    assertEquals(observed.turn(turn), Left(refused))
    assertEquals(observed.step(step), Left(refused))
    assertEquals(calls.get(), Vector(ModelClient.Cycle.Turn, ModelClient.Cycle.Step))
    assertEquals(progress.cycles.get(), calls.get())
    assertEquals(progress.beats.get(), 4)
