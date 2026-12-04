package com.histmersion.util.console

trait Console:
  def line(text: String): Unit
  def problem(text: String): Unit

object Console:
  def standard: Console = Standard

  private object Standard extends Console:
    def line(text: String): Unit = System.out.println(text)
    def problem(text: String): Unit = System.err.println(text)
