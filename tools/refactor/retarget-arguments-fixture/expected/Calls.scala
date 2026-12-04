package fixture

import fixture.Api.GoalLink
import fixture.Domain.Linked

object Calls:
  def plain(goals: Goals): Boolean = goals.link("g", Linked.Ref("a"), Some(Linked.Note("n")))
  def qualified(goals: Goals): Boolean = goals.link("g", Linked.Ref("b"), None)
  def mapped(goals: Goals, note: Option[String]): Boolean = goals.link("g", Linked.Ref("c"), note.map(Linked.Note(_)))
  def ascribed(goals: Goals): Boolean = goals.unlink("g", (Linked.Ref("d"): Linked.Ref))
  def first(goals: Goals): Boolean = goals.unlink(GoalLink.Ref("g").value, Linked.Ref("e"))
  def other(o: Other): Boolean = o.link("g", GoalLink.Ref("f"), Some(GoalLink.Note("n")))
  val kept: GoalLink.Ref = GoalLink.Ref("h")
