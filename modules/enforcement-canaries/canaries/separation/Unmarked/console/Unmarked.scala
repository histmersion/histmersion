package com.histmersion.util.console.canary

final class Unmarked:
  private var current = 0

  def get: Int = current

  def set(value: Int): Unit = current = value
