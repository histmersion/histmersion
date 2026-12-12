package com.histmersion.domain.automation.subjects

import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.Pure
import java.time.Instant

final case class AgentRun(id: AgentRun.Id, started: AgentRun.Start) derives CanEqual

object AgentRun:
  type Id = Id.T
  object Id extends Newtype[String, Pure]

  type Start = Start.T
  object Start extends Newtype[Instant, Pure]

  type Round = Round.T
  object Round extends Newtype[Int, Pure]:
    private[subjects] def numbered(number: Int): Round = carry(number)

  type Kind = Kind.T
  object Kind extends Newtype[String, Pure]:
    def agent: Kind = Kind("agent")

  final case class Step(run: Id, name: Step.Name) derives CanEqual

  object Step:
    type Name = Name.T
    object Name extends Newtype[String, Pure]:
      private val snapshot = "snapshot-"

      def round(name: Name): Option[Round] =
        val written = unwrap(name)
        Option
          .when(written.startsWith(snapshot))(written.drop(snapshot.length).takeWhile(_ != '-'))
          .filter(digits => digits.nonEmpty && digits.forall(_.isDigit))
          .flatMap(_.toIntOption)
          .map(Round.numbered)

      def snapshots: Name = Name("snapshot-%")

  def rounds(steps: Vector[Step]): Map[Id, Round] =
    steps
      .flatMap(step => Step.Name.round(step.name).map(round => step.run -> round))
      .groupMap((run, _) => run)((_, round) => round)
      .map((run: Id, rounds: Vector[Round]) => run -> rounds.max)

  def starts(runs: Vector[AgentRun]): Map[Id, Start] = runs.map(run => run.id -> run.started).toMap
