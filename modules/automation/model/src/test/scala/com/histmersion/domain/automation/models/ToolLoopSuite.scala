package com.histmersion
package domain.automation.models

import domain.automation.agents.{AgentTool, ToolName}
import domain.kernel.problem.Problems
import util.nonempty.NonEmptyVector

import munit.FunSuite

import java.util.concurrent.atomic.AtomicReference

final class ToolLoopSuite extends FunSuite:
  val search: ModelTurn.Offered = ModelTurn.Offered(
    ToolName("search"),
    AgentTool.Contribution.Description("Search"),
    AgentTool.Contribution.Schema("{}")
  )

  val braced: Answer[String] = new Answer[String]:
    def shape: Answer.Shape = Answer.Shape(Answer.Schema("{}"), None)
    def decode(text: Message.Text): Either[Answer.Decoding, String] =
      if text == Message.Text("") then Left(Answer.Decoding.NotJson(Answer.Reason("exhausted input")))
      else if text == Message.Text("{}") then Right("{}")
      else Left(Answer.Decoding.Mismatch(Answer.Path(".x"), Answer.Reason("missing required field")))

  def usage(output: Usage.Tokens): Usage =
    Usage(
      input = Usage.Tokens(100L),
      output = output,
      cacheRead = Usage.Tokens.none,
      cacheWrite = Usage.Tokens.none,
      reasoning = Usage.Tokens.none
    )

  final private class Scripted(turns: List[ModelTurn], offered: Set[ModelClient.Feature]) extends ModelClient:
    private val left = AtomicReference(turns)
    private val sent: AtomicReference[Vector[ModelTurn.Request]] = AtomicReference(Vector.empty[ModelTurn.Request])
    def asked: Vector[ModelTurn.Request] = sent.get()
    def ref: ModelRef = ModelRef(ModelRef.Provider("scripted"), ModelRef.Model("m"))
    def features: Set[ModelClient.Feature] = offered
    def turn(request: ModelTurn.Request): Either[Problems, ModelTurn] =
      val _ = sent.updateAndGet(_ :+ request)
      left.getAndUpdate(_.drop(1)).headOption.toRight(fail("no scripted turn"))

  private val a = ModelTurn.ServedBy("a")
  private val b = ModelTurn.ServedBy("b")
  private val searchTool = ToolName("search")

  private def turn(
      text: Message.Text,
      stop: ModelTurn.Stop,
      served: ModelTurn.ServedBy,
      calls: Message.Call*
  ): ModelTurn =
    ModelTurn(
      Option.when(!text.blank)(text),
      calls.toVector,
      stop,
      Some(usage(if served == b then Usage.Tokens(50L) else Usage.Tokens(10L))),
      served
    )

  private def call(id: Message.Call.Id, tool: ToolName): Message.Call = Message.Call(id, tool, Message.Call.Input("{}"))

  private val runner: ToolLoop.Runner = called =>
    if called.tool == ToolName("search") then Message.Text("ran search") else Message.Text("ran another")

  private inline def step(inline maxIterations: Int): ToolLoop.Step[String] =
    ToolLoop.Step(
      ToolLoop.System("s"),
      Message.Text("ask"),
      Vector(search),
      braced,
      ToolLoop.Iteration(maxIterations),
      ToolLoop.MaxTokens(100)
    )

  private val all = Set(ModelClient.Feature.Tools, ModelClient.Feature.IterationMarkers)

  test("markers before each later call, tools withheld on the last, unknown tools answered, the busiest model first"):
    val client = Scripted(
      List(
        turn(
          Message.Text("look"),
          ModelTurn.Stop.ToolUse,
          a,
          call(Message.Call.Id("1"), searchTool),
          call(Message.Call.Id("2"), ToolName("query"))
        ),
        turn(Message.Text(""), ModelTurn.Stop.ToolUse, a, call(Message.Call.Id("3"), searchTool)),
        turn(Message.Text("{}"), ModelTurn.Stop.EndTurn, b)
      ),
      all
    )
    val result = ToolLoop(step(3), runner, ToolLoop.Decider.never).run(client).fold(p => fail(p.toString), identity)
    val asked = client.asked
    assertEquals(asked.map(_.tools.size), Vector(1, 1, 0))
    assertEquals(asked(1).messages.last, Message.User(Message.Text("[Iteration 2 of 3]")))
    assertEquals(asked(2).messages.last, Message.User(Message.Text("[Iteration 3 of 3]")))
    assert(!asked(2).messages.contains(Message.User(Message.Text("[Iteration 2 of 3]"))))
    assertEquals(
      result.ran.map(_.output),
      Vector(Message.Text("ran search"), Message.Text("Tool not found: query"), Message.Text("ran search"))
    )
    assertEquals(result.finish, ToolLoop.Finish.IterationLimit)
    assertEquals(result.answer, Right("{}"))
    assertEquals(result.servedBy, Vector(ModelTurn.ServedBy("b"), ModelTurn.ServedBy("a")))
    assertEquals(result.usage.input.count, 300L)
    assertEquals(result.history.last, Message.Assistant(Message.Text("{}"), Vector.empty))

  test("a provider without markers or tools is sent neither"):
    val client = Scripted(List(turn(Message.Text("{}"), ModelTurn.Stop.EndTurn, a)), Set.empty)
    val result = ToolLoop(step(3), runner, ToolLoop.Decider.never).run(client)
    assertEquals(client.asked.map(_.tools.size), Vector(0))
    assertEquals(result.map(_.finish), Right(ToolLoop.Finish.Answered))

  test("a forced final answer replaces the marker with the instruction and withholds tools"):
    val forced = ToolLoop.Finish.Forced(ToolLoop.Reason("zz-stop"))
    val decider: ToolLoop.Decider = spent =>
      if spent.completed.count >= 1 then
        ToolLoop.Decision.FinishNow(ToolLoop.Reason("zz-stop"), Message.Text("Answer now."))
      else ToolLoop.Decision.Continue
    val client = Scripted(
      List(
        turn(Message.Text(""), ModelTurn.Stop.ToolUse, a, call(Message.Call.Id("1"), searchTool)),
        turn(Message.Text("{}"), ModelTurn.Stop.EndTurn, a)
      ),
      all
    )
    val result = ToolLoop(step(5), runner, decider).run(client).fold(p => fail(p.toString), identity)
    assertEquals(client.asked(1).messages.last, Message.User(Message.Text("Answer now.")))
    assertEquals(client.asked(1).tools, Vector.empty)
    assertEquals(result.finish, forced)
    assertEquals(result.iterations.count, 2)

  test("a cut answer is not the schema's, naming the token limit and how it began"):
    val client = Scripted(List(turn(Message.Text("{\"w"), ModelTurn.Stop.MaxTokens, a)), all)
    val result = ToolLoop(step(2), runner, ToolLoop.Decider.never).run(client).fold(p => fail(p.toString), identity)
    assertEquals(
      result.answer,
      Left(
        ToolLoop.Problem
          .Undecoded(Answer.Decoding.NotSchema, Some(ToolLoop.Finish.TokenLimit), Some(Message.Text("{\"w")))
      )
    )

  test("an empty natural answer is undecodable without a finish; a mismatch on the last call names it"):
    val empty = ToolLoop(step(2), runner, ToolLoop.Decider.never)
      .run(Scripted(List(turn(Message.Text(""), ModelTurn.Stop.Other, a)), all))
      .fold(p => fail(p.toString), identity)
    assertEquals(
      empty.answer,
      Left(ToolLoop.Problem.Undecoded(Answer.Decoding.NotJson(Answer.Reason("exhausted input")), None, None))
    )
    assertEquals(empty.history, Vector(Message.User(Message.Text("ask"))))
    val mismatch = ToolLoop(step(1), runner, ToolLoop.Decider.never)
      .run(Scripted(List(turn(Message.Text("nope"), ModelTurn.Stop.EndTurn, a)), all))
      .fold(p => fail(p.toString), identity)
    assertEquals(mismatch.finish, ToolLoop.Finish.IterationLimit)
    assertEquals(
      mismatch.answer,
      Left(
        ToolLoop.Problem.Undecoded(
          Answer.Decoding.Mismatch(Answer.Path(".x"), Answer.Reason("missing required field")),
          Some(ToolLoop.Finish.IterationLimit),
          Some(Message.Text("nope"))
        )
      )
    )

  test("a provider's failure ends the loop with its problems"):
    val failing = new ModelClient:
      def ref: ModelRef = ModelRef(ModelRef.Provider("p"), ModelRef.Model("m"))
      def features: Set[ModelClient.Feature] = Set.empty
      def turn(request: ModelTurn.Request): Either[Problems, ModelTurn] =
        Left(
          util.nonempty.NonEmptyVector.one(
            ModelClients.Problem.Limited(ref, None)
          )
        )
    assertEquals(
      ToolLoop(step(2), runner, ToolLoop.Decider.never).run(failing).left.map(_.toVector),
      Left(Vector(ModelClients.Problem.Limited(ModelRef(ModelRef.Provider("p"), ModelRef.Model("m")), None)))
    )
    val observed = ToolLoop(step(2), runner, ToolLoop.Decider.never).observed(failing)
    assertEquals(observed.result.usage, Usage.none)
    assertEquals(observed.result.calls, Vector.empty)
    assertEquals(observed.result.history, Vector(Message.User(Message.Text("ask"))))
    val runtime = new StepClient:
      def ref: ModelRef = failing.ref
      def features: Set[ModelClient.Feature] = Set.empty
      def turn(request: ModelTurn.Request): Either[Problems, ModelTurn] = failing.turn(request)
      def step(request: ModelStep.Request): Either[Problems, ModelStep.Ran] =
        Left(NonEmptyVector.one(ModelClients.Problem.Limited(ref, None)))
    val stepped = ToolLoop(step(2), runner, ToolLoop.Decider.never).observed(runtime, whole)
    assertEquals(stepped.failure, observed.failure)
    assertEquals(stepped.result, observed.result)

  private def whole = ModelStep(Some(ModelStep.Role("probe")), Vector(ToolName("search")), Vector.empty, None, None)

  test("an observed provider failure retains prior calls, usage, tool results and the failed request marker"):
    val model = ModelRef(ModelRef.Provider("scripted"), ModelRef.Model("m"))
    val problem = ModelClients.Problem.Limited(model, None)
    val called = call(Message.Call.Id("before-failure"), searchTool)
    val initial = turn(Message.Text("look"), ModelTurn.Stop.ToolUse, a, called)
    val count = AtomicReference(0)
    val client = new ModelClient:
      def ref: ModelRef = model
      def features: Set[ModelClient.Feature] = Set(ModelClient.Feature.Tools, ModelClient.Feature.IterationMarkers)
      def turn(request: ModelTurn.Request): Either[Problems, ModelTurn] =
        if count.getAndUpdate(_ + 1) == 0 then Right(initial)
        else Left(NonEmptyVector.one(problem))
    val observed = ToolLoop(step(3), runner, ToolLoop.Decider.never).observed(client)
    assertEquals(observed.failure.map(_.toVector), Some(Vector(problem)))
    assertEquals(observed.answer.left.map(_.toVector), Left(Vector(problem)))
    assertEquals(observed.result.answer, Left(problem))
    assertEquals(observed.result.usage, initial.usage.getOrElse(Usage.none))
    assertEquals(observed.result.calls, Vector(ToolLoop.Call(a, initial.usage.getOrElse(Usage.none))))
    assertEquals(observed.result.ran, Vector(ToolLoop.Ran(called, ToolLoop.Iteration(1), Message.Text("ran search"))))
    assertEquals(
      observed.result.history,
      Vector(
        Message.User(Message.Text("ask")),
        Message.Assistant(Message.Text("look"), Vector(called)),
        Message.ToolResult(called.id, called.tool, Message.Text("ran search")),
        Message.User(Message.Text("[Iteration 2 of 3]"))
      )
    )
    assertEquals(count.get(), 2)

  final private class Stepped(answer: ModelStep.Ran) extends StepClient:
    private val sent: AtomicReference[Vector[ModelStep.Request]] = AtomicReference(Vector.empty[ModelStep.Request])
    def asked: Vector[ModelStep.Request] = sent.get()
    def ref: ModelRef = ModelRef(ModelRef.Provider("runtime"), ModelRef.Model("m"))
    def features: Set[ModelClient.Feature] = Set.empty
    def turn(request: ModelTurn.Request): Either[Problems, ModelTurn] =
      val _ = request
      Left(NonEmptyVector.one(ModelClients.Problem.Limited(ref, None)))
    def step(request: ModelStep.Request): Either[Problems, ModelStep.Ran] =
      val _ = sent.updateAndGet(_ :+ request)
      Right(answer)

  test("a command-line runtime runs the whole step once: its tool calls, answer, usage and models become the result"):
    val searched = call(Message.Call.Id("c1"), ToolName("search"))
    val client = Stepped(
      ModelStep.Ran(
        history = Vector(
          Message.Assistant(Message.Text(""), Vector(searched)),
          Message.ToolResult(searched.id, searched.tool, Message.Text("found")),
          Message.Assistant(Message.Text("{}"), Vector.empty)
        ),
        answer = Some(Message.Text("{}")),
        said = Some(Message.Text("Done.")),
        finish = ModelStep.Finish.Answered,
        turns = ToolLoop.Iteration(2),
        calls = Vector(ToolLoop.Call(ModelTurn.ServedBy("served"), usage(Usage.Tokens(7L)))),
        usage = usage(Usage.Tokens(7L))
      )
    )
    val result =
      ToolLoop(step(3), runner, ToolLoop.Decider.never).run(client, whole).fold(p => fail(p.toString), identity)
    assertEquals(result.answer, Right("{}"))
    assertEquals(result.finish, ToolLoop.Finish.Answered)
    assertEquals(result.iterations, ToolLoop.Iteration(2))
    assertEquals(result.ran, Vector(ToolLoop.Ran(searched, ToolLoop.Iteration(1), Message.Text("found"))))
    assertEquals(result.servedBy, Vector(ModelTurn.ServedBy("served")))
    assertEquals(result.history.headOption, Some(Message.User(Message.Text("ask"))))
    assertEquals(client.asked.map(asked => (asked.offered, asked.step)), Vector((Vector(ToolName("search")), whole)))

  test("a runtime's failed step keeps its reason as the finish, and the answer is not decoded"):
    val reason = ToolLoop.Reason("claude -p exited 1 without a result")
    val client = Stepped(
      ModelStep.Ran(
        Vector.empty,
        answer = Some(Message.Text("{}")),
        said = Some(Message.Text("{}")),
        ModelStep.Finish.Failed(reason),
        ToolLoop.Iteration(1),
        Vector.empty,
        usage(Usage.Tokens.none)
      )
    )
    val result =
      ToolLoop(step(3), runner, ToolLoop.Decider.never).run(client, whole).fold(p => fail(p.toString), identity)
    assertEquals(result.finish, ToolLoop.Finish.Forced(reason))
    assert(result.answer.isLeft, result.answer.toString)
