package com.histmersion
package domain.automation.goals

import hearth.kindlings.optics.syntax.*
import com.histmersion.domain.automation.ItemStatus
import com.histmersion.lint.tolerated
import com.histmersion.lint.LintRule
import com.histmersion.domain.ManagerPolicy
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.Newtype

final case class Work(
    itemId: Work.ItemId,
    kind: Work.Kind,
    status: ItemStatus.Wire,
    target: Work.Target = Work.Target(""),
    person: Work.Person = Work.Person(false),
    focusHeld: Work.FocusHeld = Work.FocusHeld(false),
    personHeld: Work.PersonHeld = Work.PersonHeld(false),
    approval: Option[Work.Approval] = None,
    approvalByPerson: Work.ApprovalByPerson = Work.ApprovalByPerson(false)
):
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def waitsForPerson: Boolean = approval.isDefined && approvalByPerson.value

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def runnable: Boolean = !waitsForPerson && !personHeld.value

object Work:
  export ManagerPolicy.Item.Kind

  type ItemId = ItemId.T
  object ItemId extends Newtype[Long, Pure]
  type Target = Target.T
  object Target extends Newtype[String, Pure]
  type Person = Person.T
  object Person extends Newtype[Boolean, Pure]
  type FocusHeld = FocusHeld.T
  object FocusHeld extends Newtype[Boolean, Pure]
  type PersonHeld = PersonHeld.T
  @tolerated(LintRule.G9Prefix, "pending G9 (namespaces, not prefixes)")
  object PersonHeld extends Newtype[Boolean, Pure]
  type Approval = Approval.T
  object Approval extends Newtype[Long, Pure]
  type ApprovalByPerson = ApprovalByPerson.T
  @tolerated(LintRule.G9Prefix, "pending G9 (namespaces, not prefixes)")
  object ApprovalByPerson extends Newtype[Boolean, Pure]

  extension (w: Work)
    def blockers(all: List[Work]): List[Work] =
      val kinds = ManagerPolicy.Item.Kind
      if w.kind == kinds.ProposeArticles then all.filter(_.kind == kinds.PlanGoalItem)
      else if w.kind == kinds.ArticleReview then all.filter(p => p.kind == kinds.InferFilter && p.target == w.target)
      else Nil
