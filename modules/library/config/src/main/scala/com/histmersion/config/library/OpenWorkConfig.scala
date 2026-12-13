package com.histmersion
package config.library

import domain.automation.subjects.Approval
import kernel.Newtype
import kernel.boundary.config.NewtypeConfig.given

import hearth.kindlings.sconfigderivation.{ConfigDecodingError, ConfigReader}
import io.github.iltotore.iron.constraint.any.Pure
import org.ekrich.config.Config

import java.util.Locale

final case class OpenWorkConfig(
    articlePlan: OpenWorkConfig.Mode,
    goalPlan: OpenWorkConfig.Mode,
    articlePublish: OpenWorkConfig.Mode
) derives ConfigReader:
  def automatic: Set[Approval.Kind] =
    Vector(
      Approval.Kind("article-plan") -> articlePlan,
      Approval.Kind("goal-plan") -> goalPlan,
      Approval.Kind("article-publish") -> articlePublish
    ).collect {
      case (kind, mode) if OpenWorkConfig.Mode.checked(mode) => kind
    }.toSet

object OpenWorkConfig:
  type Mode = Mode.T
  object Mode extends Newtype[String, Pure]:
    private[OpenWorkConfig] def checked(mode: Mode): Boolean =
      Set("auto", "checked").contains(unwrap(mode).trim.toLowerCase(Locale.ROOT))
  def read(root: Config): Either[ConfigDecodingError, OpenWorkConfig] =
    ConfigReader[OpenWorkConfig].from(root.getValue("histmersion.agents.approvals"))
