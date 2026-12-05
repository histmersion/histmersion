package com.histmersion.plugin.api

trait Settings

trait Plugin:
  def register(settings: Settings, context: Plugin.Context): Either[String, Unit]

object Plugin:
  trait Context
