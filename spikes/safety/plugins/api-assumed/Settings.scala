package com.histmersion.plugin.api

trait Settings:
  def text(key: Settings.Key): Either[Plugin.Failure, Option[Settings.Text]]
  def texts(key: Settings.Key): Either[Plugin.Failure, Vector[Settings.Text]]
  def number(key: Settings.Key): Either[Plugin.Failure, Option[Settings.Number]]
  def flag(key: Settings.Key): Either[Plugin.Failure, Option[Settings.Flag]]
  def credential(key: Settings.Key): Either[Plugin.Failure, Option[Credential]]

@scala.caps.assumeSafe
object Settings:
  type Key = Key.T
  object Key extends Plugin.Value[String]

  type Text = Text.T
  object Text extends Plugin.Value[String]

  type Number = Number.T
  object Number extends Plugin.Value[Long]

  type Flag = Flag.T
  object Flag extends Plugin.Value[Boolean]
