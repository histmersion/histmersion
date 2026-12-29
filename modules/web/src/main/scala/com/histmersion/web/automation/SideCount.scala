package com.histmersion
package web.automation

import api.automation.approvals.{Approval, ApprovalOperations}
import api.kernel.operation.Permission
import api.kernel.style.Class
import kernel.boundary.dom.DomValue
import web.kernel.entitlement.{Allowed, Entitlements}
import web.kernel.markup.Classes
import web.kernel.request.{Fetcher, Request}

import com.raquo.laminar.api.L.*

import scala.math.Ordering.Implicits.infixOrderingOps

final class SideCount(transport: Fetcher, ticks: EventStream[Unit]):
  def decisions(held: Entitlements): HtmlElement =
    held.allowed[Permission.ResearchRead].fold(span()) { allowed =>
      given Allowed[Permission.ResearchRead] = allowed
      val digest = Request.of(ApprovalOperations, ApprovalOperations.Digest, transport)
      val badge = digest.state.map(_.shown.flatMap(found => SideCount.badge(found.total))).distinct
      span(
        child.maybe <-- badge.map(
          _.map(text => span(Classes.of(Class.SideCount, Class.SideCountAttn), aria.hidden := true, text))
        ),
        ticks --> (_ => digest.run(())),
        onMountCallback(_ => digest.run(()))
      )
    }

object SideCount:
  def most: Approval.Count = Approval.Count(99)

  def badge(total: Approval.Count): Option[String] =
    if total <= Approval.Count(0) then None
    else if total > most then Some(s"${summon[DomValue[Approval.Count]].write(most)}+")
    else Some(summon[DomValue[Approval.Count]].write(total))
