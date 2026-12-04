package com.histmersion.util.settings

import com.histmersion.domain.kernel.grant.Granted
import com.histmersion.domain.kernel.problem.Problems
import java.util.concurrent.atomic.AtomicReference

trait SettingsService:
  def page(within: Option[Setting.Key])(using Granted.SettingsRead): Either[Problems, Page]

object SettingsService:
  def apply(source: SettingsSource, restart: Page.Restart): SettingsService = Implementation(source, restart)

  final case class State(header: Page.Header, catalogue: Catalogue, readings: Vector[Setting.Reading]) derives CanEqual

  final private class Implementation(source: SettingsSource, restart: Page.Restart) extends SettingsService:
    def page(within: Option[Setting.Key])(using Granted.SettingsRead): Either[Problems, Page] =
      source.readings.map(readings =>
        Page.of(Page.Header(source.file, source.setup, restart), source.catalogue, readings, within)
      )

  final class InMemory(state: AtomicReference[State]) extends SettingsService:
    def page(within: Option[Setting.Key])(using Granted.SettingsRead): Either[Problems, Page] =
      val current = state.get
      Right(Page.of(current.header, current.catalogue, current.readings, within))
