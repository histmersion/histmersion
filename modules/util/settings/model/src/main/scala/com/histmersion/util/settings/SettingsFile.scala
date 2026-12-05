package com.histmersion.util.settings

import com.histmersion.domain.kernel.problem.Problems
import java.util.concurrent.atomic.AtomicReference

trait SettingsFile extends SettingsFile.Reading:
  def replace(text: Page.File.Text): Either[Problems, Option[Write.Backup]]

object SettingsFile:
  trait Reading:
    def read: Either[Problems, Option[Page.File.Text]]
    def included(file: Setting.Lock.File): Either[Problems, Option[Page.File.Text]]

  final class InMemory(
      written: AtomicReference[Option[Page.File.Text]],
      includes: Map[Setting.Lock.File, Page.File.Text]
  ) extends SettingsFile:
    def this(written: AtomicReference[Option[Page.File.Text]]) = this(written, Map.empty)

    def read: Either[Problems, Option[Page.File.Text]] = Right(written.get)

    def included(file: Setting.Lock.File): Either[Problems, Option[Page.File.Text]] = Right(includes.get(file))

    def replace(text: Page.File.Text): Either[Problems, Option[Write.Backup]] =
      val before = written.getAndSet(Some(text))
      Right(before.map(_ => Write.Backup("histmersion.conf.bak")))
