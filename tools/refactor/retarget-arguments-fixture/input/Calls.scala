package fixture

import fixture.Api.GoalLink

object Calls:
  def plain(goals: Goals): Boolean = goals.link("g", GoalLink.Ref("a"), Some(GoalLink.Note("n")))
  def qualified(goals: Goals): Boolean = goals.link("g", Api.GoalLink.Ref("b"), None)
  def mapped(goals: Goals, note: Option[String]): Boolean = goals.link("g", GoalLink.Ref("c"), note.map(GoalLink.Note(_)))
  def ascribed(goals: Goals): Boolean = goals.unlink("g", (GoalLink.Ref("d"): GoalLink.Ref))
  def first(goals: Goals): Boolean = goals.unlink(GoalLink.Ref("g").value, GoalLink.Ref("e"))
  def other(o: Other): Boolean = o.link("g", GoalLink.Ref("f"), Some(GoalLink.Note("n")))
  val kept: GoalLink.Ref = GoalLink.Ref("h")
