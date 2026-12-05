package com.histmersion.server

import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.kernel.boundary.json.NewtypeJson.given
import com.histmersion.util.settings.{Page, Setting, SettingsFile, Write}
import com.histmersion.util.storage.{Content, Files, Key, Location, Root}
import sttp.tapir.{Codec, CodecFormat, DecodeResult}

final class StoredSettingsFile(root: Root) extends SettingsFile:
  def read: Either[Problems, Option[Page.File.Text]] =
    Files.mount(Location.UserConfig, root).flatMap { files =>
      if !files.exists(StoredSettingsFile.file) then Right(None)
      else files.read(StoredSettingsFile.file).map(content => StoredSettingsFile.text(content.text))
    }

  def included(file: Setting.Lock.File): Either[Problems, Option[Page.File.Text]] =
    Key.lift.parsed(file) match
      case Left(_)    => Right(None)
      case Right(key) =>
        Files.mount(Location.UserConfig, root).flatMap { files =>
          if !files.exists(key) then Right(None)
          else files.read(key).map(content => StoredSettingsFile.text(content.text))
        }

  def replace(text: Page.File.Text): Either[Problems, Option[Write.Backup]] =
    Files.mount(Location.UserConfig, root).flatMap { files =>
      for
        backup <-
          if !files.exists(StoredSettingsFile.file) then Right(None)
          else
            files
              .read(StoredSettingsFile.file)
              .flatMap(files.write(StoredSettingsFile.backup, _))
              .map(_ => Some(Write.Backup("histmersion.conf.bak")))
        _ <- files.write(StoredSettingsFile.file, Content.utf8(StoredSettingsFile.codec.encode(text)))
      yield backup
    }

object StoredSettingsFile:
  private def file: Key = Key("histmersion.conf")
  private def backup: Key = Key("histmersion.conf.bak")

  private def codec: Codec[String, Page.File.Text, CodecFormat.TextPlain] =
    summon[Codec[String, Page.File.Text, CodecFormat.TextPlain]]

  private def text(written: String): Option[Page.File.Text] = codec.decode(written) match
    case DecodeResult.Value(found) => Some(found)
    case _                         => None
