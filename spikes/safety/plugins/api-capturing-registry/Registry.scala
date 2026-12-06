package com.histmersion.plugin.api

trait Registry[A]:
  def add(id: Registry.Id, contribution: A^): Either[Plugin.Failure, Unit]

@scala.caps.assumeSafe
object Registry:
  type Id = Id.T
  object Id extends Plugin.Value[String]
