package com.histmersion
package util.data.cluster

import domain.kernel.problem.{Outcome, Problem}
import kernel.Newtype
import util.database.DatabaseSettings
import util.process.{ExitCode, Run}

import io.github.iltotore.iron.constraint.any.Pure
import io.github.iltotore.iron.constraint.numeric.Positive

import java.time.Duration
import java.util.Locale

object Cluster:
  type Port = Port.T
  object Port extends Newtype[Int, Positive]:
    extension (port: Port) def number: Number = Number.of(unwrap(port).toString)
    private[cluster] def read(text: Text): Option[Port] = Text.said(text).trim.toIntOption.flatMap(refine(_).toOption)

  type Major = Major.T
  object Major extends Newtype[Int, Positive]:
    def written(text: Text): Option[Major] = Text.said(text).trim.toIntOption.flatMap(refine(_).toOption)
    def reported(text: Text): Option[Major] =
      val said = Text.said(text)
      val mark = "(PostgreSQL)"
      Option(said.indexOf(mark))
        .filter(_ >= 0)
        .map(at => said.drop(at + mark.length).trim.takeWhile(_.isDigit))
        .flatMap(_.toIntOption)
        .flatMap(refine(_).toOption)

  type Text = Text.T
  object Text extends Newtype[String, Pure]:
    private[cluster] def of(text: String): Text = carry(text)
    private[cluster] def said(text: Text): String = unwrap(text)

  type Number = Number.T
  object Number extends Newtype[String, Pure]:
    private[cluster] def of(text: String): Number = carry(text)
    private[cluster] def digits(number: Number): String = unwrap(number)

  type Seconds = Seconds.T
  object Seconds extends Newtype[Int, Positive]:
    extension (seconds: Seconds)
      def period: Duration = Duration.ofSeconds(unwrap(seconds).toLong)
      def number: Number = Number.of(unwrap(seconds).toString)

  type Bytes = Bytes.T
  object Bytes extends Newtype[Long, Pure]:
    def last(size: Bytes, window: Bytes): (Bytes, Bytes) =
      val length = unwrap(window).min(unwrap(size)).max(0L)
      (carry(unwrap(size) - length), carry(length))

  type Lines = Lines.T
  object Lines extends Newtype[Int, Positive]:
    def last(text: Text, lines: Lines): Text =
      Text.of(Text.said(text).linesIterator.toVector.takeRight(unwrap(lines)).mkString("\n"))

  final case class Tail(window: Bytes, lines: Lines) derives CanEqual

  final case class Settings(
      port: Port,
      start: Seconds,
      stop: Seconds,
      tuning: Tuning,
      tools: Run.Limits,
      logTail: Tail
  ) derives CanEqual

  enum Platform derives CanEqual:
    case MacOs, Linux

  enum Contents derives CanEqual:
    case Absent
    case Initialised(major: Major)
    case Foreign

  enum Server derives CanEqual:
    case Stopped
    case Running(port: Option[Port])

  enum Listener derives CanEqual:
    case Silent, Answering

  object Listener:
    def answered(exit: ExitCode): Listener =
      if exit == ExitCode.Success || exit == ExitCode(1) then Answering else Silent

  final case class Facts(contents: Contents, server: Server, listener: Listener) derives CanEqual

  enum Step derives CanEqual:
    case Initialise, Start, Adopt

  enum Stop derives CanEqual:
    case Fast, Immediate

  object Stop:
    def after(tried: Stop, exit: ExitCode): Option[Stop] = (tried, exit.verdict) match
      case (Fast, ExitCode.Verdict.NonZero) => Some(Immediate)
      case (Fast, ExitCode.Verdict.Zero)    => None
      case (Immediate, _)                   => None

  enum Supervision derives CanEqual:
    case Supervised, External

  enum Refused extends Problem derives CanEqual:
    case NoBundledPostgres
    case UnknownBundledVersion
    case IncompatibleMajor(found: Major, bundled: Major)
    case NotAClusterDirectory
    case PortTakenByAnotherServer(port: Port)
    case RunningOnAnotherPort(running: Option[Port], configured: Port)
    case InitialisationFailed(exit: ExitCode)
    case StartFailed(exit: ExitCode, log: Text)

    def outcome: Outcome = this match
      case NoBundledPostgres           => Outcome.Unavailable
      case UnknownBundledVersion       => Outcome.Fault
      case IncompatibleMajor(_, _)     => Outcome.Conflict
      case NotAClusterDirectory        => Outcome.Conflict
      case PortTakenByAnotherServer(_) => Outcome.Conflict
      case RunningOnAnotherPort(_, _)  => Outcome.Conflict
      case InitialisationFailed(_)     => Outcome.Fault
      case StartFailed(_, _)           => Outcome.Unavailable

  def plan(facts: Facts, bundled: Major, port: Port): Either[Refused, Vector[Step]] =
    (facts.contents, facts.server, facts.listener) match
      case (Contents.Initialised(found), _, _) if found != bundled =>
        Left(Refused.IncompatibleMajor(found = found, bundled = bundled))
      case (Contents.Foreign, _, _)                                 => Left(Refused.NotAClusterDirectory)
      case (_, Server.Running(Some(running)), _) if running == port => Right(Vector(Step.Adopt))
      case (_, Server.Running(running), _)                          => Left(Refused.RunningOnAnotherPort(running, port))
      case (_, Server.Stopped, Listener.Answering)                  => Left(Refused.PortTakenByAnotherServer(port))
      case (Contents.Absent, Server.Stopped, Listener.Silent)       => Right(Vector(Step.Initialise, Step.Start))
      case (Contents.Initialised(_), Server.Stopped, Listener.Silent) => Right(Vector(Step.Start))

  def listening(postmaster: Text): Option[Port] =
    Text.said(postmaster).linesIterator.drop(3).nextOption().flatMap(line => Port.read(Text.of(line)))

  def supervision(url: DatabaseSettings.Url, port: Port): Supervision =
    val written = Text.said(Text.lift.carried(url)).trim
    val authority = written.stripPrefix("jdbc:postgresql://").takeWhile(character => character != '/')
    val colon = authority.lastIndexOf(':')
    val bracketed = authority.lastIndexOf(']')
    val (host, number) =
      if colon > bracketed then (authority.take(colon), authority.drop(colon + 1)) else (authority, "")
    val loopback = Set("127.0.0.1", "localhost", "[::1]", "::1").contains(host.toLowerCase(Locale.ROOT))
    val sameCluster = written.startsWith("jdbc:postgresql://") && loopback &&
      Port.read(Text.of(number)).contains(port)
    if sameCluster then Supervision.Supervised else Supervision.External

  def options(port: Port, settings: Vector[Tuning.Setting]): Text =
    val listening = Vector(
      s"-p ${Number.digits(port.number)}",
      "-c listen_addresses=127.0.0.1",
      "-c unix_socket_directories=''"
    )
    val tuned = settings.map(setting =>
      s"-c ${Tuning.Setting.Name.text(setting.name)}=${Tuning.Setting.Value.text(setting.value)}"
    )
    Text.of((listening ++ tuned).mkString(" "))
