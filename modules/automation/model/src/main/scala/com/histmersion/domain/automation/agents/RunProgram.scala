package com.histmersion
package domain.automation.agents

import domain.automation.models.{ModelRef, ToolLoop}
import domain.kernel.creator.Creator
import domain.kernel.problem.Problems
import util.jobs.RunJobs

import java.time.Duration

import scala.caps.SharedCapability

trait RunProgram extends SharedCapability:
  def pipeline: RunJobs.Pipeline
  def version: RunJobs.Version
  def admitted(request: RunService.Request): Either[Problems, Unit] =
    val _ = request
    Right(())
  def run(record: RunService.Record, steps: RunSteps, models: RunProgram.Models^)(using
      Creator
  ): Either[RunSteps.Halt, Unit]

object RunProgram:
  trait Models:
    def diagnosedFor[Ts <: Tuple, A, B](
        definition: AgentDefinition[Ts],
        role: AgentRole,
        name: Checkpoint.Name,
        ref: ModelRef,
        question: ToolLoop.Step[A],
        raw: RunSteps.Codec[A],
        codec: RunSteps.Codec[B],
        retries: StepState.MaxRetries,
        limit: Duration,
        allowed: Vector[ToolName]
    )(validate: (A, RunSteps.Round) -> Either[RunSteps.Rejection, B]): Either[RunSteps.Halt, B]

    def model[Ts <: Tuple, A](
        definition: AgentDefinition[Ts],
        name: Checkpoint.Name,
        ref: ModelRef,
        question: ToolLoop.Step[A],
        codec: RunSteps.Codec[A],
        retries: StepState.MaxRetries,
        limit: Duration,
        allowed: Vector[ToolName]
    )(validate: A -> Either[RunSteps.Feedback, A]): Either[RunSteps.Halt, A] =
      checked(definition, name, ref, question, raw = codec, codec = codec, retries, limit, allowed)((answer, _) =>
        validate(answer)
      )

    def checkedFor[Ts <: Tuple, A, B](
        definition: AgentDefinition[Ts],
        role: AgentRole,
        name: Checkpoint.Name,
        ref: ModelRef,
        question: ToolLoop.Step[A],
        raw: RunSteps.Codec[A],
        codec: RunSteps.Codec[B],
        retries: StepState.MaxRetries,
        limit: Duration,
        allowed: Vector[ToolName]
    )(validate: (A, RunSteps.Round) -> Either[RunSteps.Feedback, B]): Either[RunSteps.Halt, B] =
      val _ = role
      checked(definition, name, ref, question, raw = raw, codec = codec, retries, limit, allowed)(validate)

    def checked[Ts <: Tuple, A, B](
        definition: AgentDefinition[Ts],
        name: Checkpoint.Name,
        ref: ModelRef,
        question: ToolLoop.Step[A],
        raw: RunSteps.Codec[A],
        codec: RunSteps.Codec[B],
        retries: StepState.MaxRetries,
        limit: Duration,
        allowed: Vector[ToolName]
    )(validate: (A, RunSteps.Round) -> Either[RunSteps.Feedback, B]): Either[RunSteps.Halt, B]

    def branch[Ts <: Tuple, A, B](
        definition: AgentDefinition[Ts],
        name: Checkpoint.Name,
        ref: ModelRef,
        question: ToolLoop.Step[A],
        raw: RunSteps.Codec[A],
        codec: RunSteps.Codec[B],
        retries: StepState.MaxRetries,
        limit: Duration,
        allowed: Vector[ToolName]
    )(validate: (A, RunSteps.Round) -> Either[RunSteps.Feedback, B]): RunSteps.Branch[B]^
