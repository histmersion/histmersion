package com.histmersion
package domain.automation.models

import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

enum PlanPool derives CanEqual:
  case ClaudePlan, ChatgptPlan

  def pool: Billing.Pool = this match
    case ClaudePlan  => Billing.Pool("claude-plan")
    case ChatgptPlan => Billing.Pool("chatgpt-plan")

  def title: PlanPool.Title = this match
    case ClaudePlan  => PlanPool.Title("Claude plan")
    case ChatgptPlan => PlanPool.Title("ChatGPT plan")

object PlanPool:
  type Title = Title.T
  object Title extends Newtype[String, Pure]

  def named(pool: Billing.Pool): Option[PlanPool] = values.find(_.pool == pool)

  def of(ref: ModelRef, logins: Logins): Option[PlanPool] =
    ModelRef.Wire.text(ref.provider) match
      case "claude-code" if logins.claudeCode == Login.Plan => Some(ClaudePlan)
      case "codex" if logins.codex == Login.Plan            => Some(ChatgptPlan)
      case "opencode" if logins.opencode == Login.Plan && ModelRef.Wire.text(ref.model).startsWith("openai/") =>
        Some(ChatgptPlan)
      case _ => None

  enum Login derives CanEqual:
    case Plan, ApiKey

  final case class Logins(claudeCode: Login, codex: Login, opencode: Login) derives CanEqual

  object Logins:
    def plans: Logins = Logins(claudeCode = Login.Plan, codex = Login.Plan, opencode = Login.ApiKey)
