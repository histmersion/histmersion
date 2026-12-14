package com.histmersion
package util.settings

import domain.kernel.problem.Problems
import util.database.SharedState

trait SettingsFile extends SettingsFile.Reading:
  def replace(text: Page.File.Text): Either[Problems, Option[Write.Backup]]

object SettingsFile:
  trait Reading:
    def read: Either[Problems, Option[Page.File.Text]]
    def included(file: Setting.Lock.File): Either[Problems, Option[Page.File.Text]]

  final class InMemory(
      written: SharedState[Option[Page.File.Text]],
      includes: Map[Setting.Lock.File, Page.File.Text]
  ) extends SettingsFile:
    def this(written: SharedState[Option[Page.File.Text]]) = this(written, Map.empty)

    def read: Either[Problems, Option[Page.File.Text]] =
      Right(written.get())

    def included(file: Setting.Lock.File): Either[Problems, Option[Page.File.Text]] =
      Right(includes.get(file))

    def replace(text: Page.File.Text): Either[Problems, Option[Write.Backup]] =
      written.joined {
        val before = written.getAndSet(Some(text))
        Right(before.map(_ => Write.Backup("histmersion.conf.bak")))
      }
