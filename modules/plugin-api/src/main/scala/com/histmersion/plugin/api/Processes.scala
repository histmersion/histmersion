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

  /** Runs the program the launch's `command` setting names: a key of the plugin's own block that the manifest's
    * `commands` grant lists, holding a name on the server's `PATH` or a full path. The program starts in an empty
    * scratch folder with the host's base environment (`PATH`, `HOME`, the user, locale, time zone, `TMPDIR`) and the
    * launch's entries, never another of the server's variables. Its standard input gets one line per input part, the
    * hidden parts first and then the text parts, each in its order, and is then closed. A [[Processes.Part.Hidden]]
    * part is revealed by the host into the program only: it never reaches a log, a failure or the plugin. The run is
    * stopped after `timeout` seconds or the host's bound, whichever is shorter. An unset command, or one the grant does
    * not list, is `Broken(Ungranted)`; a credential that did not resolve `Invalid` naming its setting; a program that
    * cannot be started, or overruns, `Unreachable`; output beyond the host's bound `Broken(Garbled)`. A non-zero exit
    * is an answer.
    */
  def launch(launch: Processes.Launch): Either[Plugin.Failure, Processes.Launched]

object Processes:
  final case class Launch(
      command: Settings.Key,
      arguments: Vector[Argument],
      input: Vector[Part],
      environment: Vector[(Variable, Part)],
      timeout: Plugin.Failure.Seconds
  ) derives CanEqual

  /** A piece of text handed to a launched program: written as is, or a credential of the plugin's settings. */
  enum Part derives CanEqual:
    case Text(value: Part.Value)
    case Hidden(credential: Credential)

  object Part:
    type Value = Value.T
    object Value extends Plugin.Value[String]

  /** The name of an environment variable a launch sets: `BW_SESSION`. */
  type Variable = Variable.T
  object Variable extends Plugin.Value[String]

  /** A launched program's standard output, line by line, its exit, and the tail of its standard error. */
  final case class Launched(lines: Vector[Launched.Line], exit: Ran.Exit, diagnostics: Launched.Diagnostics)
      derives CanEqual

  object Launched:
    type Line = Line.T
    object Line extends Plugin.Value[String]

    type Diagnostics = Diagnostics.T
    object Diagnostics extends Plugin.Value[String]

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
