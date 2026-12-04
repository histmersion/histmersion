package fixture

object Api:
  object GoalLink:
    final case class Ref(value: String)
    final case class Note(value: String)

object Domain:
  object Linked:
    final case class Ref(value: String)
    final case class Note(value: String)

trait Goals:
  def link(goal: String, ref: Api.GoalLink.Ref | Domain.Linked.Ref, note: Option[Api.GoalLink.Note | Domain.Linked.Note]): Boolean
  def unlink(goal: String, ref: Api.GoalLink.Ref | Domain.Linked.Ref): Boolean

trait Other:
  def link(goal: String, ref: Api.GoalLink.Ref, note: Option[Api.GoalLink.Note]): Boolean
