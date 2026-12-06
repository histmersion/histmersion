package com.histmersion.util.console.canary

object AliasedInputOutput:
  def overwrite(input: Array[Int]^, output: Array[Int]^): Unit = output(0) = input(0)

  def forbidden(): Unit =
    val array = Array(1)
    overwrite(array, array)
