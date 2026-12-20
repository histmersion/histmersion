package com.histmersion
package domain.automation.models

import domain.kernel.problem.Problems
import util.nonempty.NonEmptyVector

import munit.FunSuite
import org.scalacheck.{Gen, Prop, Test}

import java.util.concurrent.atomic.AtomicInteger

final class FirstCallClientSuite extends FunSuite:
  final private class Answering(inputs: Vector[Option[Long]]) extends ModelClient:
    private val left = AtomicInteger(0)
    def ref: ModelRef = ModelRef(ModelRef.Provider("p"), ModelRef.Model("m"))
    def features: Set[ModelClient.Feature] = Set.empty
    def turn(request: ModelTurn.Request): Either[Problems, ModelTurn] =
      inputs.lift(left.getAndIncrement()).flatten match
        case None        => Left(NonEmptyVector.one(Spending.Problem.Unconfigured))
        case Some(input) =>
          Right(
            ModelTurn(
              None,
              Vector.empty,
              ModelTurn.Stop.EndTurn,
              Some(
                Usage(
                  input = Usage.Tokens.of(input),
                  output = Usage.Tokens.none,
                  cacheRead = Usage.Tokens.none,
                  cacheWrite = Usage.Tokens.none,
                  reasoning = Usage.Tokens.none
                )
              ),
              ModelTurn.ServedBy("m")
            )
          )

  private val request = ModelTurn.Request(
    system = ToolLoop.System("s"),
    messages = Vector(Message.User(Message.Text("hello"))),
    tools = Vector.empty,
    answer = Answer.Shape(Answer.Schema("{}"), None),
    maxTokens = ToolLoop.MaxTokens.of(16),
    iteration = ToolLoop.Iteration(1),
    maxIterations = ToolLoop.Iteration(1)
  )

  test("the first call's input tokens are kept, whatever the later calls report (master's first-call probe)"):
    val result = Test.check(
      Test.Parameters.default.withMinSuccessfulTests(500),
      Prop.forAll(Gen.nonEmptyListOf(Gen.option(Gen.choose(0L, 100_000L))).map(_.toVector)) { inputs =>
        val client = FirstCallClient(Answering(inputs))
        val _ = inputs.map(_ => client.turn(request))
        client.tokens.map(_.count) == inputs.headOption.flatten.filter(_ > 0L)
      }
    )
    assert(result.passed, result.status.toString)
