package com.histmersion.domain.library.canary

object Caught:
  final class Failure[A] extends Exception

  def value(raw: => Int): Int = try raw
  catch { case _: Failure[String] => 0 }
