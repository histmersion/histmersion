package com.histmersion
package plugin.api

import scala.caps.SharedCapability
import scala.language.experimental.safe

/** The command-line tools a plugin's manifest grants (`tools` in `META-INF/histmersion/grants/<id>.conf`). The host
  * resolves a tool's name to the program it runs and bounds every run in time and output; a tool the manifest does not
  * name, or one the host has no bounds for, is `Broken(Ungranted)`. Standard input is closed, standard error is merged
  * into the output. A call blocks the calling thread while the program runs, at most for its time bound.
  */
trait Processes extends SharedCapability:
  /** One run. A program that cannot be started, or overruns its time, is `Unreachable`; one whose output exceeds the
    * host's bound is `Broken(Garbled)`. A non-zero exit is an answer, not a failure.
    */
  def run(tool: Processes.Tool, arguments: Vector[Processes.Argument]): Either[Plugin.Failure, Processes.Ran]

object Processes:
  /** A tool's name as the manifest grants it: `calibredb`. */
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
