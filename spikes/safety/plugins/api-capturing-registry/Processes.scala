package com.histmersion.plugin.api

import scala.caps.SharedCapability

trait Processes extends SharedCapability:
  def run(tool: Processes.Tool, arguments: Vector[Processes.Argument]): Either[Plugin.Failure, Processes.Ran]

@scala.caps.assumeSafe
object Processes:
  type Tool = Tool.T
  object Tool extends Plugin.Value[String]

  type Argument = Argument.T
  object Argument extends Plugin.Value[String]

  final case class Ran(exit: Ran.Exit, output: Ran.Output)

  object Ran:
    type Exit = Exit.T
    object Exit extends Plugin.Value[Int]

    type Output = Output.T
    object Output extends Plugin.Value[IArray[Byte]]
