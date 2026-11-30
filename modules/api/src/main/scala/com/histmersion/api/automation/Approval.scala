package com.histmersion
package api.automation

import com.histmersion.api.WireEnumValues
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{tolerated, LintRule}
import com.histmersion.api.Wording
import com.histmersion.api.json.TwoStates

@tolerated(LintRule.Direction, "pending G12 (a domain names only lower places)")
object Approval:
  type Note = Note.T
  object Note extends Newtype[String, Pure]:
    given Display[T] = Display(_.value)

    private def text(n: Note): String = n.value

    extension (n: Note)
      def byAutopilot: Boolean = text(n).startsWith(DecidedBy.AutopilotNote)

      def withoutAutopilotMark: Note = Note(text(n).stripPrefix(DecidedBy.AutopilotNote).trim)
  type Outcome = Outcome.T
  object Outcome extends Newtype[String, Pure]:
    extension (o: Outcome) def appliedAutomatically: Boolean = o.value.startsWith(DecidedBy.AutoResult)

  enum Kind(val wire: Kind.Wire, val blocking: Kind.Blocking) derives CanEqual:
    case StatusChange extends Kind(Kind.Wire("status-change"), Kind.Blocking.Advisory)
    case Edge extends Kind(Kind.Wire("edge"), Kind.Blocking.Advisory)
    case GoalPlan extends Kind(Kind.Wire("goal-plan"), Kind.Blocking.Blocking)
    case ArticlePublish extends Kind(Kind.Wire("article-publish"), Kind.Blocking.Blocking)

    case ArticleFilter extends Kind(Kind.Wire("article-filter"), Kind.Blocking.Advisory)

    case ArticlePlan extends Kind(Kind.Wire("article-plan"), Kind.Blocking.Advisory)

    case HintEffect extends Kind(Kind.Wire("hint-effect"), Kind.Blocking.Advisory)

    def aboutSubject: Boolean = (this != StatusChange && this != Edge)

    def proposesFilter: Boolean = (this == ArticleFilter)

    def proposesArticles: Boolean = (this == ArticlePlan)

  object Kind:
    type Wire = Wire.T
    object Wire extends Newtype[String, Pure], EnumWire[Kind]:
      extension (wire: Wire) def normalised: Wire = Wire(wire.value.trim.toLowerCase(java.util.Locale.ROOT))
      extension (wire: Wire) def enumWire: WireEnumValues.Wire = WireEnumValues.Wire(wire.value)
    enum Blocking derives CanEqual:
      case Blocking, Advisory
    object Blocking extends TwoStates[Blocking]:
      extension (blocking: Blocking) def blocking: Boolean = blocking == Blocking

    def parse(s: Wire): Option[Kind] = values.find(_.wire == s.normalised)

    given WireEnumValues[Kind]:
      def all: Array[Kind] = values
      def wire(e: Kind): WireEnumValues.Wire = e.wire.enumWire
      def fromWire(s: WireEnumValues.Wire): Option[Kind] = parse(Wire.of(s))

  enum Mode(val wire: Mode.Wire) derives CanEqual:
    case Manual extends Mode(Mode.Wire("manual"))
    case Auto extends Mode(Mode.Wire("auto"))

  object Mode:
    type Wire = Wire.T
    object Wire extends Newtype[String, Pure]:
      extension (wire: Wire) def normalised: Wire = Wire(wire.value.trim.toLowerCase(java.util.Locale.ROOT))

    def parse(s: Wire): Option[Mode] = values.find(_.wire == s.normalised)

  enum State(val wire: State.Wire) derives CanEqual:
    case Open extends State(State.Wire("open"))
    case Approved extends State(State.Wire("approved"))
    case Rejected extends State(State.Wire("rejected"))
    case Failed extends State(State.Wire("failed"))

  object State:
    type Wire = Wire.T
    object Wire extends Newtype[String, Pure]:
      given Display[T] =
        Display(wire => parse(wire).fold(Wording.humanize(Wording.Id(wire.value)))(Wording.approvalState))

    @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
    def parse(s: Wire): Option[State] = values.find(_.wire == Wire((s).value.trim.toLowerCase(java.util.Locale.ROOT)))

  enum DecidedBy(val wire: DecidedBy.Wire, val describe: DecidedBy.Describe):
    case Person extends DecidedBy(DecidedBy.Wire("person"), DecidedBy.Describe("decided by a person"))
    case Autopilot
        extends DecidedBy(DecidedBy.Wire("autopilot"), DecidedBy.Describe("decided by the autopilot's checks"))
    case Auto
        extends DecidedBy(DecidedBy.Wire("auto"), DecidedBy.Describe("applied when proposed (an auto approval mode)"))

  object DecidedBy:
    type Wire = Wire.T
    object Wire extends Newtype[String, Pure]:
      extension (wire: Wire) def normalised: Wire = Wire(wire.value.trim.toLowerCase(java.util.Locale.ROOT))
    type Describe = Describe.T
    object Describe extends Newtype[String, Pure]

    val AutopilotNote = "autopilot:"

    val AutoResult = "applied automatically"

    def parse(s: Wire): Option[DecidedBy] = values.find(_.wire == s.normalised)

    def of(state: State.Wire, note: Option[Note], result: Option[Outcome]): Option[DecidedBy] =
      if state == State.Open.wire then None
      else if note.exists(_.byAutopilot) then Some(Autopilot)
      else if note.isEmpty && result.exists(_.appliedAutomatically) then Some(Auto)
      else Some(Person)
