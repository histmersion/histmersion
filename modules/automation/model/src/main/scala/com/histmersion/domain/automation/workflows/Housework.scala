package com.histmersion
package domain.automation.workflows

import domain.automation.autopilot.{AutoDecisions, AutopilotPolicy, AutopilotService}
import domain.kernel.problem.Problems
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

trait Housework:
  def name: Housework.Name
  def cadence: Housework.Cadence
  def due(facts: Housework.Facts): Housework.Due
  def run(facts: Housework.Facts): Either[Problems, Housework.Done]

object Housework:
  type Name = Name.T
  object Name extends Newtype[String, Pure]

  type Note = Note.T
  object Note extends Newtype[String, Pure]

  enum Cadence derives CanEqual:
    case EachTick
    case Stamped(stamp: AutopilotService.Cadence)

  enum Quiet derives CanEqual:
    case Idle
    case Busy(why: Note)

  final case class Facts(
      now: AutopilotService.At,
      last: Option[AutopilotService.At],
      switch: AutopilotService.Switch,
      drainage: AutoDecisions.Drainage,
      quiet: Quiet
  ) derives CanEqual

  enum Due derives CanEqual:
    case Now
    case Later
    case Waits(why: Note)

  enum Done derives CanEqual:
    case Enqueued(job: Note)
    case Written(note: Note)

  trait Busy:
    def quiet: Quiet

  object Busy:
    def never: Busy = new Busy:
      def quiet: Quiet = Quiet.Idle

  def periodic(facts: Facts, every: AutopilotPolicy.Hours): Due =
    if facts.switch == AutopilotService.Switch.Off then Due.Later
    else
      AutopilotPolicy.due(
        facts.last.map(AutopilotPolicy.At.lift.rewrapped(_)),
        every,
        AutopilotPolicy.At.lift.rewrapped(facts.now)
      ) match
        case AutopilotPolicy.Due.Later => Due.Later
        case AutopilotPolicy.Due.Now   =>
          facts.quiet match
            case Quiet.Idle      => Due.Now
            case Quiet.Busy(why) => Due.Waits(why)
