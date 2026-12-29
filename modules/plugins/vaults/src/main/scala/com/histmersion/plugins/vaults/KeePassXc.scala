package com.histmersion
package plugins.vaults

import plugin.api.{Credential, Log, Plugin as Spi, Processes, Registry, SecretVault, Settings}

import java.util.regex.Pattern

import scala.annotation.tailrec
import scala.language.experimental.captureChecking

object KeePassXc:
  final class Plugin extends Spi:
    def info: Spi.Info = Spi.Info(Spi.Info.Id("keepassxc"), Spi.Info.Version("0.1.0"), Spi.Spi.current)

    def register(settings: Settings, context: Spi.Context): Either[Spi.Failure, Unit] =
      for
        database <- settings
          .text(Settings.Key("database"))
          .flatMap(_.map(_.plain.trim).filter(_.nonEmpty).toRight(invalid("database")))
        keyFile <- settings.text(Settings.Key("key-file")).map(_.map(_.plain.trim).filter(_.nonEmpty))
        password <- settings.credential(Settings.Key("password"))
        attribute <- VaultSettings.field(settings, Settings.Key("attribute"))
        timeout <- VaultSettings.seconds(settings, Settings.Key("timeout-seconds"))
        touch <- VaultSettings.seconds(settings, Settings.Key("yubikey-timeout-seconds"))
        written <- settings
          .texts(Settings.Key("yubikey"))
          .orElse(settings.text(Settings.Key("yubikey")).map(_.toVector))
        slots <- written.foldLeft(Right(Vector.empty): Either[Spi.Failure, Vector[Slot]])((before, text) =>
          before.flatMap(done =>
            Slot.parsed(text.plain).map(slot => if done.contains(slot) then done else done :+ slot)
          )
        )
        detecting <- settings.text(Settings.Key("ykman")).map(_.exists(_.plain.trim.nonEmpty))
        _ <- context.secretVaults.add(
          Registry.Id("keepassxc"),
          Vault(
            Opening(database, keyFile, password, timeout = timeout, touch = touch),
            attribute,
            slots,
            detecting,
            context.log,
            context.processes
          )
        )
      yield ()

  final case class Opening(
      database: String,
      keyFile: Option[String],
      password: Option[Credential],
      timeout: Spi.Failure.Seconds,
      touch: Spi.Failure.Seconds
  ):
    def unlocking(slot: Option[Slot]): Vector[String] =
      keyFile.toVector.flatMap(path => Vector("-k", path)) ++ slot.toVector.flatMap(key => Vector("-y", key.shown)) ++
        (if password.isEmpty then Vector("--no-password") else Vector.empty)

    def input: Vector[Processes.Part] = password.toVector.map(Processes.Part.Hidden(_))

    def waiting(slot: Option[Slot]): Spi.Failure.Seconds = if slot.isEmpty then timeout else touch

    def file: String = database.split('/').lastOption.getOrElse(database)

  final case class Slot(slot: Int, serial: Option[Long]) derives CanEqual:
    def shown: String = serial.fold(slot.toString)(number => s"$slot:$number")

  object Slot:
    def parsed(text: String): Either[Spi.Failure, Slot] =
      text.trim.split(':').toVector match
        case Vector(slot) if slot == "1" || slot == "2" => Right(Slot(slot.toInt, None))
        case Vector(slot, serial) if (slot == "1" || slot == "2") && serial.matches("[0-9]{1,12}") =>
          Right(Slot(slot.toInt, Some(serial.toLong)))
        case _ => Left(invalid("yubikey"))

  def serials(lines: Vector[String]): Set[Long] =
    lines.map(_.trim).filter(_.matches("[0-9]{1,12}")).map(_.toLong).toSet

  def planned(slots: Vector[Slot], connected: Option[Set[Long]]): Vector[Slot] =
    connected.fold(slots)(present => slots.filter(slot => slot.serial.forall(present.contains)))

  enum Said derives CanEqual:
    case Locked, NoEntry, NotTouched, KeyAbsent, Challenge, Other

  object Said:
    def of(said: String): Said =
      if Vector("invalid credentials", "wrong key", "unable to unlock").exists(said.contains) then Locked
      else if said.contains("could not find entry") then NoEntry
      else if Vector("timed out waiting", "user interaction").exists(said.contains) then NotTouched
      else if Vector(
          "could not find hardware key",
          "could not find interface",
          "please plug it in",
          "please connect it",
          "no yubikey",
          "yubikey not found",
          "no hardware key",
          "no challenge-response key"
        ).exists(said.contains)
      then KeyAbsent
      else if Vector("challenge-response", "challenge response", "slot is not configured", "usb error", "hardware key")
          .exists(said.contains)
      then Challenge
      else Other

  def escaped(text: String): String =
    text.flatMap(character =>
      if character == ' ' || character == '\t' || character == '"' || character == '\\' then s"\\$character"
      else character.toString
    )

  def shown(reference: VaultReference): String =
    s"show -q -a ${escaped(reference.field.plain)} ${escaped(reference.item.plain)}"

  def answers(lines: Vector[String], asked: Vector[VaultReference]): Option[Vector[Option[String]]] =
    val output = lines.mkString("\n")
    val last = output.substring(output.lastIndexOf('\n') + 1)
    val prompt = last.substring(0, last.indexOf("> ") + 2)
    if !last.endsWith("> ") || prompt.trim.length < 2 then None
    else
      val segments = output.split(Pattern.quote(prompt), -1).toVector.drop(1)
      Option.when(segments.size >= asked.size)(
        segments
          .zip(asked)
          .map((segment, reference) =>
            val command = shown(reference)
            Option(
              segment.stripPrefix(command + "\r\n").stripPrefix(command + "\n").stripSuffix("\n").stripSuffix("\r")
            )
              .filter(_.nonEmpty)
          )
      )

  def refusal(said: Said, opening: Opening): Spi.Failure = said match
    case Said.Locked =>
      Spi.Failure.Refused(
        Spi.Failure.Reason.of(s"${opening.file} did not unlock: check key-file, yubikey and password = \"env:<NAME>\"")
      )
    case Said.NoEntry    => Spi.Failure.NotFound
    case Said.NotTouched => Spi.Failure.Refused(Spi.Failure.Reason("the YubiKey was not touched in time"))
    case Said.KeyAbsent | Said.Challenge =>
      Spi.Failure.Refused(Spi.Failure.Reason("no configured YubiKey answered the challenge"))
    case Said.Other => Spi.Failure.Refused(Spi.Failure.Reason.of(s"keepassxc-cli did not open ${opening.file}"))

  private def invalid(field: String): Spi.Failure = Spi.Failure.Invalid(Spi.Failure.Field.of(field))

  final class Vault(
      opening: Opening,
      attribute: VaultReference.Field,
      slots: Vector[Slot],
      detecting: Boolean,
      log: Log^,
      processes: Processes^
  ) extends SecretVault:
    def resolve(reference: SecretVault.Reference): Either[Spi.Failure, SecretVault.Revealed] =
      resolveAll(Vector(reference)).headOption.fold(Left(Spi.Failure.Broken(Spi.Failure.Breakage.Internal)))(_._2)

    override def resolveAll(
        references: Vector[SecretVault.Reference]
    ): Vector[(SecretVault.Reference, Either[Spi.Failure, SecretVault.Revealed])] =
      val parsed = references.distinct.map(reference => reference -> VaultReference.parsed(reference, attribute))
      val asked = parsed.collect { case (reference, Right(found)) => reference -> found }
      val answered = if asked.isEmpty then Vector.empty else opened(asked)
      parsed.map((reference, found) =>
        reference -> found.flatMap(_ =>
          answered
            .collectFirst { case (done, answer) if done == reference => answer }
            .getOrElse(Left(Spi.Failure.Broken(Spi.Failure.Breakage.Internal)))
        )
      )

    private def opened(
        asked: Vector[(SecretVault.Reference, VaultReference)]
    ): Vector[(SecretVault.Reference, Either[Spi.Failure, SecretVault.Revealed])] =
      val tried = if slots.isEmpty then Vector(None) else planned(slots, connected).map(Some(_))
      if tried.isEmpty then
        asked.map((reference, _) =>
          reference -> Left(Spi.Failure.Refused(Spi.Failure.Reason("none of the configured YubiKeys is connected")))
        )
      else attempted(tried.toList, asked)

    @tailrec private def attempted(
        tried: List[Option[Slot]],
        asked: Vector[(SecretVault.Reference, VaultReference)]
    ): Vector[(SecretVault.Reference, Either[Spi.Failure, SecretVault.Revealed])] =
      tried match
        case Nil           => asked.map((reference, _) => reference -> Left(refusal(Said.KeyAbsent, opening)))
        case slot :: later =>
          slot.foreach(key =>
            log.info(
              Log.Line.of(
                s"opening ${opening.file} with YubiKey ${key.shown} for ${asked.size} reference(s): touch it if it " +
                  s"blinks (waiting up to ${opening.touch.plain} s)"
              )
            )
          )
          val outcome = if asked.size == 1 then single(slot, asked) else session(slot, asked)
          outcome match
            case Left(Said.KeyAbsent | Said.Challenge) if later.nonEmpty => attempted(later, asked)
            case Left(said)   => asked.map((reference, _) => reference -> Left(refusal(said, opening)))
            case Right(found) => found

    private def single(
        slot: Option[Slot],
        asked: Vector[(SecretVault.Reference, VaultReference)]
    ): Either[Said, Vector[(SecretVault.Reference, Either[Spi.Failure, SecretVault.Revealed])]] =
      asked.headOption.toRight(Said.Other).flatMap { (reference, wanted) =>
        processes.launch(
          Processes.Launch(
            Settings.Key("cli"),
            (Vector("show", "-q", "-a", wanted.field.plain) ++ opening.unlocking(slot) ++
              Vector(opening.database, wanted.item.plain)).map(VaultReference.argument),
            opening.input,
            Vector.empty,
            opening.waiting(slot)
          )
        ) match
          case Left(Spi.Failure.Unreachable) if slot.nonEmpty => Left(Said.NotTouched)
          case Left(failure)                                  => Right(Vector(reference -> Left(failure)))
          case Right(launched)                                =>
            VaultReference.answered(launched) match
              case Some(revealed) => Right(Vector(reference -> Right(revealed)))
              case None           =>
                Said.of(VaultReference.said(launched)) match
                  case Said.NoEntry => Right(Vector(reference -> Left(Spi.Failure.NotFound)))
                  case said @ (Said.Locked | Said.NotTouched | Said.KeyAbsent | Said.Challenge | Said.Other) =>
                    Left(said)
      }

    private def session(
        slot: Option[Slot],
        asked: Vector[(SecretVault.Reference, VaultReference)]
    ): Either[Said, Vector[(SecretVault.Reference, Either[Spi.Failure, SecretVault.Revealed])]] =
      processes.launch(
        Processes.Launch(
          Settings.Key("cli"),
          (Vector("open", "-q") ++ opening.unlocking(slot) ++ Vector(opening.database)).map(VaultReference.argument),
          opening.input ++ asked.map((_, wanted) => VaultReference.line(shown(wanted))) :+ VaultReference.line("exit"),
          Vector.empty,
          opening.waiting(slot)
        )
      ) match
        case Left(Spi.Failure.Unreachable) if slot.nonEmpty => Left(Said.NotTouched)
        case Left(failure)   => Right(asked.map((reference, _) => reference -> Left(failure)))
        case Right(launched) =>
          answers(launched.lines.map(_.plain), asked.map(_._2)) match
            case Some(found) =>
              Right(
                asked
                  .zip(found)
                  .map((pair, value) => pair._1 -> value.map(SecretVault.Revealed.of).toRight(Spi.Failure.NotFound))
              )
            case None =>
              Said.of(VaultReference.said(launched)) match
                case Said.Other => Right(asked.map((reference, _) => reference -> Left(refusal(Said.Other, opening))))
                case said @ (Said.Locked | Said.NoEntry | Said.NotTouched | Said.KeyAbsent | Said.Challenge) =>
                  Left(said)

    private def connected: Option[Set[Long]] =
      if !detecting then None
      else
        processes
          .launch(
            Processes.Launch(
              Settings.Key("ykman"),
              Vector("list", "--serials").map(VaultReference.argument),
              Vector.empty,
              Vector.empty,
              opening.timeout
            )
          )
          .toOption
          .filter(_.exit.plain == 0)
          .map(launched => serials(launched.lines.map(_.plain)))
