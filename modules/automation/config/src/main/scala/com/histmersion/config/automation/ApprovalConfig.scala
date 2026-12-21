package com.histmersion
package config.automation

import domain.automation.approvals.ApprovalService
import kernel.Newtype
import kernel.boundary.config.NewtypeConfig.given

import hearth.kindlings.sconfigderivation.{ConfigDecodingError, ConfigReader}
import io.github.iltotore.iron.constraint.numeric.{GreaterEqual, LessEqual, Positive}
import org.ekrich.config.Config

import java.time.Duration

final case class ApprovalConfig(
    listLimit: ApprovalConfig.Size,
    listMost: ApprovalConfig.Size,
    noteLimit: ApprovalConfig.Size,
    autoWait: Option[ApprovalConfig.Seconds]
) derives ConfigReader:
  def settings: ApprovalService.Settings =
    ApprovalService.Settings(limits, autoWait.flatMap(ApprovalConfig.Seconds.duration))
  def limits: ApprovalService.Limits = ApprovalService.Limits(
    page = ApprovalService.Size.lift.carried(listLimit),
    most = ApprovalService.Size.lift.carried(listMost),
    note = ApprovalService.Size.lift.carried(noteLimit)
  )

object ApprovalConfig:
  type Size = Size.T
  object Size extends Newtype[Int, Positive]

  type Seconds = Seconds.T
  object Seconds extends Newtype[Long, GreaterEqual[0] & LessEqual[2147483647L]]:
    private[ApprovalConfig] def duration(seconds: Seconds): Option[Duration] =
      Option.when(unwrap(seconds) > 0L)(Duration.ofSeconds(unwrap(seconds)))

  def read(root: Config): Either[ConfigDecodingError, ApprovalConfig] =
    ConfigReader[ApprovalConfig].from(root.getValue("histmersion.agents.approvals"))
