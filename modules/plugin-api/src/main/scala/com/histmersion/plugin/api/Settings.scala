package com.histmersion
package plugin.api

import scala.language.experimental.safe

/** The plugin's settings block, `histmersion.plugins.<id>`, as the host read it: the user's settings over the plugin's
  * defaults (`META-INF/histmersion/plugins/<id>.conf` in its jar). A user's key the defaults do not name keeps the
  * plugin from registering at all: the host reports it failed, naming the key, and never calls [[Plugin.register]]. A
  * value of the wrong kind answers `Invalid` naming the key. An absent key, or one set to `null`, is `None`.
  */
trait Settings:
  def text(key: Settings.Key): Either[Plugin.Failure, Option[Settings.Text]]
  def texts(key: Settings.Key): Either[Plugin.Failure, Vector[Settings.Text]]
  def number(key: Settings.Key): Either[Plugin.Failure, Option[Settings.Number]]
  def flag(key: Settings.Key): Either[Plugin.Failure, Option[Settings.Flag]]
  def credential(key: Settings.Key): Either[Plugin.Failure, Option[Credential]]

  /** The entries of a block of named texts (`env { NAME = "1" }`), sorted by name; an entry set to `null` is `None`. A
    * block that is absent is empty; a key that names no block is `Invalid`.
    */
  def entries(key: Settings.Key): Either[Plugin.Failure, Vector[(Settings.Key, Option[Settings.Text])]]

object Settings:
  /** A key relative to the plugin's block, dotted for a nested one: `per-host`, `limits.per-host`. */
  type Key = Key.T
  object Key extends Plugin.Value[String]

  type Text = Text.T
  object Text extends Plugin.Value[String]

  type Number = Number.T
  object Number extends Plugin.Value[Long]

  type Flag = Flag.T
  object Flag extends Plugin.Value[Boolean]
