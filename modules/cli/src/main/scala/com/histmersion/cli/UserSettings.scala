package com.histmersion

import kernel.Refusal
import kernel.boundary.cli.NewtypeCli.spelled
import kernel.boundary.json.NewtypeJson.given

package cli {

  import cli.kernel.{Exit, Shell}
  import config.settings.{CliConfig, LayeredSettings, Layers}
  import domain.kernel.problem.{Problem, Problems}
  import util.settings.{Cli, OwnerKey, Page, Setting, SettingsFile}
  import util.storage.{Files, Key, Location, Root, StorageProblem}

  import sttp.tapir.{Codec, CodecFormat, DecodeResult}

  final class UserSettings(reference: String, directory: Root, file: Key, environment: Map[String, String]):
    def reach: Either[UserSettings.Unready, Shell.Reach] =
      loaded.map(_.reach)

    def loaded: Either[UserSettings.Unready, UserSettings.Ready] =
      val stored = UserSettings.Stored(directory, file)
      for
        written <- stored.read.left.map(UserSettings.Unready.Unread(_))
        included <- LayeredSettings.included(written, stored).left.map(UserSettings.Unready.Unread(_))
        layers <- Layers
          .of(reference, Layers.UserFile.of(path = None, written = written, included = included), environment)
          .left
          .map(UserSettings.Unready.Unsettled(_))
        read <- CliConfig
          .read(layers.resolved)
          .left
          .map(refused => UserSettings.Unready.Undecoded(refused.getMessage))
        key <- UserSettings.chosen(
          environment.get("HISTMERSION_TOKEN"),
          UserSettings.token(read.cli.tokenFile).flatMap {
            case Some(found) => Right(Some(found))
            case None        => UserSettings.owned(directory)
          }
        )
      yield UserSettings.Ready(
        reach = Shell.Reach(server = Some(read.cli.serverUrl.spelled), key = key),
        layers = layers,
        following = read.following
      )

  object UserSettings:
    final case class Ready(reach: Shell.Reach, layers: Layers, following: Cli.Following)

    enum Unready derives CanEqual:
      case Unread(problems: Problems)
      case Unsettled(problem: Setting.Problem)
      case Undecoded(reason: String)
      case Unnamed(file: Cli.TokenFile, refusal: Refusal[Key])
      case Untokened(file: Cli.TokenFile, problems: Problems)

      def sentence: String = this match
        case Unread(problems)          => s"the settings file cannot be read: ${told(problems)}"
        case Unsettled(problem)        => s"the settings cannot be read: ${problem.toString}"
        case Undecoded(reason)         => s"the settings cannot be read: $reason"
        case Unnamed(file, refusal)    => s"cli.token-file '${file.spelled}' names no file: ${refusal.reason.text}"
        case Untokened(file, problems) => s"the token file '${file.spelled}' cannot be read: ${told(problems)}"

      def exit: Exit = this match
        case Unread(_) | Untokened(_, _)                 => Exit.Fault
        case Unsettled(_) | Undecoded(_) | Unnamed(_, _) => Exit.Usage

    def chosen[P](variable: Option[String], file: => Either[P, Option[String]]): Either[P, Option[String]] =
      variable.map(_.trim).filter(_.nonEmpty) match
        case Some(set) => Right(Some(set))
        case None      => file

    def firstLine(text: String): Option[String] = text.linesIterator.map(_.trim).find(_.nonEmpty)

    private def token(file: Cli.TokenFile): Either[Unready, Option[String]] =
      file.located match
        case None                 => Right(None)
        case Some(Left(refusal))  => Left(Unready.Unnamed(file, refusal))
        case Some(Right(located)) =>
          Files
            .mount(Location.Credentials, located.directory)
            .flatMap(_.read(located.name))
            .map(content => firstLine(content.text))
            .left
            .map(Unready.Untokened(file, _))

    def owned(directory: Root): Either[Unready, Option[String]] =
      Files
        .existing(Location.Credentials, directory)
        .fold(
          _ => Right(None),
          files =>
            if files.exists(OwnerKey.file) then
              files.read(OwnerKey.file).map(content => firstLine(content.text)).left.map(Unready.Unread(_))
            else Right(None)
        )

    private def told(problems: Problems): String = problems.toVector.map(described).mkString("; ")

    private def described(problem: Problem): String = problem match
      case StorageProblem.Missing(_, key)    => s"${key.spelled} does not exist"
      case StorageProblem.NotAFile(_, key)   => s"${key.spelled} is a directory"
      case StorageProblem.Unmounted(_, _, _) => "its directory cannot be opened"
      case StorageProblem.Absent(_, _)       => "its directory does not exist"
      case StorageProblem.Failed(_, key, _)  => s"${key.spelled} cannot be read"
      case StorageProblem.Unlisted(_, key)   => s"${key.spelled} cannot be listed"
      case other                             => other.toString

    final private class Stored(directory: Root, file: Key) extends SettingsFile.Reading:
      def read: Either[Problems, Option[Page.File.Text]] = readIfThere(file)

      def included(file: Setting.Lock.File): Either[Problems, Option[Page.File.Text]] =
        Key.lift.parsed(file) match
          case Left(_)    => Right(None)
          case Right(key) => readIfThere(key)

      private def readIfThere(key: Key): Either[Problems, Option[Page.File.Text]] =
        Files.mount(Location.UserConfig, directory).flatMap { files =>
          if !files.exists(key) then Right(None) else files.read(key).map(content => text(content.text))
        }

    private def codec: Codec[String, Page.File.Text, CodecFormat.TextPlain] =
      summon[Codec[String, Page.File.Text, CodecFormat.TextPlain]]

    private def text(written: String): Option[Page.File.Text] = codec.decode(written) match
      case DecodeResult.Value(found) => Some(found)
      case _                         => None
}
