package com.histmersion
package plugin.api

import scala.caps.SharedCapability
import scala.language.experimental.safe

/** The host's side of one [[AiRuntime]] step, lent for that step only. The step has a scratch folder of its own,
  * readable by the server's user alone and deleted when the step ends, and an empty working folder inside it, so the
  * program reads no project file. Every path the program needs is a [[AiRun.Path]] the host renders as it starts the
  * program: the plugin never sees or writes an absolute path. Calls block the calling thread.
  */
trait AiRun extends SharedCapability:
  /** Writes a file into the step's scratch folder, replacing one of the same name. */
  def write(file: AiRun.File, content: AiRun.Content): Either[AiFailure, Unit]

  /** A file of the step's scratch folder, as the program left it; `NotFound` as [[AiFailure.Unreadable]]. */
  def read(file: AiRun.File): Either[AiFailure, AiRun.Content]

  /** Whether the path names a file or folder that exists now: a generated tree's role file, a configured folder. */
  def exists(path: AiRun.Path): Boolean

  /** Runs the program the `command` setting names (a key the manifest's `commands` grant lists), in the working folder,
    * with the server's environment and the launch's changes, its input on standard input, and blocks while it runs. If
    * it overruns `timeout` (seconds), it is killed with every process it started. Its output lines are kept in order,
    * its standard error's tail is the diagnostics. An unset command is [[AiFailure.Unset]], one the grant does not list
    * [[AiFailure.UngrantedCommand]], one that does not start [[AiFailure.Unlaunched]], an overrun
    * [[AiFailure.Overran]]. A non-zero exit is an answer.
    */
  def launch(launch: AiRun.Launch): Either[AiFailure, AiRun.Ran]

  /** Runs the program as [[launch]] does, for a program that serves requests on standard input while it stays open: the
    * input is written and held open, and the first line of output `answered` accepts ends the conversation, as does the
    * program's exit or the `timeout`. The program and every process it started are then stopped and its input closed.
    * The answering line is the last of the lines; a program stopped this way exits as killed, which is an answer, not a
    * failure. A program that never answers overruns: [[AiFailure.Overran]].
    */
  def converse(launch: AiRun.Launch, answered: AiRun.Ran.Line -> Boolean): Either[AiFailure, AiRun.Ran]

object AiRun:
  /** A file name in the step's scratch folder, one segment: `mcp.json`. */
  type File = File.T
  object File extends Plugin.Value[String]

  type Content = Content.T
  object Content extends Plugin.Value[String]

  /** A place the host renders into an absolute path when it starts the program. */
  enum Path derives CanEqual:
    /** Readable by the server's user alone, deleted with the step. */
    case Scratch(file: File)

    /** The step's empty working folder. */
    case Work

    /** A path below the host's generated runtime trees, `/`-separated: `claude-code/headless`. */
    case Generated(path: Path.Below)

    /** The folder one of the plugin's own settings names, a leading `~` meaning the server user's home. */
    case Setting(key: Settings.Key)

  object Path:
    type Below = Below.T
    object Below extends Plugin.Value[String]

  enum Argument derives CanEqual:
    case Text(value: Argument.Value)
    case At(path: Path)

  object Argument:
    type Value = Value.T
    object Value extends Plugin.Value[String]

  /** A change to the server's environment for the program: a variable put (a text or a rendered path) or removed. */
  enum Change derives CanEqual:
    case Put(name: Change.Name, value: Argument)
    case Remove(name: Change.Name)

  object Change:
    type Name = Name.T
    object Name extends Plugin.Value[String]

  final case class Launch(
      command: Settings.Key,
      arguments: Vector[Argument],
      changes: Vector[Change],
      input: Launch.Input,
      timeout: Plugin.Failure.Seconds
  ) derives CanEqual

  object Launch:
    type Input = Input.T
    object Input extends Plugin.Value[String]

  final case class Ran(lines: Vector[Ran.Line], exit: Ran.Exit, diagnostics: Ran.Diagnostics, drained: Ran.Drained)
      derives CanEqual

  object Ran:
    enum Drained derives CanEqual:
      case Completely

      /** A process the program started kept its output open after it exited; the host stopped reading it. */
      case Abandoned

    type Line = Line.T
    object Line extends Plugin.Value[String]

    type Exit = Exit.T
    object Exit extends Plugin.Value[Int]

    type Diagnostics = Diagnostics.T
    object Diagnostics extends Plugin.Value[String]
