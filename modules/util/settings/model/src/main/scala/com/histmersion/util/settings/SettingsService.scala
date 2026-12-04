package com.histmersion.util.settings

import com.histmersion.domain.kernel.grant.Granted
import com.histmersion.domain.kernel.problem.Problems
import java.util.concurrent.atomic.AtomicReference

trait SettingsService:
  def page(within: Option[Setting.Key])(using Granted.SettingsRead): Either[Problems, Page]

object SettingsService:
  def apply(source: SettingsSource): SettingsService = Implementation(source)

  final case class State(catalogue: Catalogue, readings: Vector[Setting.Reading]) derives CanEqual

  final private class Implementation(source: SettingsSource) extends SettingsService:
    def page(within: Option[Setting.Key])(using Granted.SettingsRead): Either[Problems, Page] =
      source.readings.map(readings => Page.of(source.catalogue, readings, within))

  final class InMemory(state: AtomicReference[State]) extends SettingsService:
    def page(within: Option[Setting.Key])(using Granted.SettingsRead): Either[Problems, Page] =
      val current = state.get
      Right(Page.of(current.catalogue, current.readings, within))
