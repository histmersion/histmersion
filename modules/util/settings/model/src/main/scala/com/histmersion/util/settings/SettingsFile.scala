package com.histmersion.util.settings

import com.histmersion.domain.kernel.problem.Problems
import java.util.concurrent.atomic.AtomicReference

trait SettingsFile:
  def read: Either[Problems, Option[Page.File.Text]]
  def replace(text: Page.File.Text): Either[Problems, Option[Write.Backup]]

object SettingsFile:
  final class InMemory(written: AtomicReference[Option[Page.File.Text]]) extends SettingsFile:
    def read: Either[Problems, Option[Page.File.Text]] = Right(written.get)

    def replace(text: Page.File.Text): Either[Problems, Option[Write.Backup]] =
      val before = written.getAndSet(Some(text))
      Right(before.map(_ => Write.Backup("histmersion.conf.bak")))
