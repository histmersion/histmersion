package com.histmersion.plugin.api

import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.Pure

/** The plugin's settings block, `histmersion.plugins.<id>`, as the host read it: the user's settings over the plugin's
  * defaults (`META-INF/histmersion/plugins/<id>.conf` in its jar). A key the defaults do not name was reported to the
  * user as unknown before [[Plugin.register]]; a value of the wrong kind answers `Invalid` naming the key. An absent
  * key, or one set to `null`, is `None`.
  */
trait Settings:
  def text(key: Settings.Key): Either[Plugin.Failure, Option[Settings.Text]]
  def texts(key: Settings.Key): Either[Plugin.Failure, Vector[Settings.Text]]
  def number(key: Settings.Key): Either[Plugin.Failure, Option[Settings.Number]]
  def flag(key: Settings.Key): Either[Plugin.Failure, Option[Settings.Flag]]
  def credential(key: Settings.Key): Either[Plugin.Failure, Option[Credential]]

object Settings:
  /** A key relative to the plugin's block, dotted for a nested one: `per-host`, `limits.per-host`. */
  type Key = Key.T
  object Key extends Newtype[String, Pure]

  type Text = Text.T
  object Text extends Newtype[String, Pure]

  type Number = Number.T
  object Number extends Newtype[Long, Pure]

  type Flag = Flag.T
  object Flag extends Newtype[Boolean, Pure]
