package com.histmersion
package domain.automation.agents.generation

import domain.kernel.problem.Problems
import kernel.Newtype
import util.nonempty.NonEmptyVector
import util.storage.{Content, Files, Key}

import com.github.plokhotnyuk.jsoniter_scala.core.readFromString
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec
import io.github.iltotore.iron.constraint.any.Pure

import java.time.Clock

import scala.util.Try

object TreeWriter:
  type Name = Name.T
  object Name extends Newtype[String, Pure]:
    private[TreeWriter] def of(raw: String): Name = carry(raw)
    extension (name: Name) private[TreeWriter] def text: String = unwrap(name)

  def write(root: Files^, tree: AgentTree, clock: Clock): Either[Problems, AgentTree.Written] =
    val located = tree.files.map(file => file -> Key.lift.parsed(file.path))
    NonEmptyVector.from(located.collect { case (file, Left(_)) => AgentTree.Refused.Unconfined(file.path) }) match
      case Some(unconfined) => Left(unconfined)
      case None             =>
        val files = located.collect { case (file, Right(key)) => key -> file }
        val previous = listed(root)
        val generated = tree.runtimes.map(runtime => s"${runtime.name}/")
        val produced = tree.files.map(_.path.text).toSet
        val changed = files.filterNot((key, file) => root.read(key).exists(_.text == file.text.written))
        val writes =
          changed.map((key, file) => root.write(key, Content.utf8(file.text.written)).left.map(_ => file.path))
        NonEmptyVector.from(writes.collect { case Left(path) => AgentTree.Refused.Unwritable(path) }) match
          case Some(unwritable) => Left(unwritable)
          case None             =>
            val gone = previous.filter(path => generated.exists(path.startsWith) && !produced.contains(path))
            gone.foreach(path =>
              Key.lift
                .parsed(Name.of(path))
                .foreach(key =>
                  val _ = root.delete(key)
                )
            )
            val login =
              if tree.runtimes.contains(AgentRuntime.ClaudeCode) then
                Files.mount(root.location, root.path(Key("claude-code/login"))).map(_ => ())
              else Right(())
            val kept = previous.filterNot(path => generated.exists(path.startsWith))
            val hashes = (kept.flatMap(path =>
              Key.lift
                .parsed(Name.of(path))
                .toOption
                .flatMap(key => root.read(key).toOption)
                .map(content => path -> Canonical.Hash.of(content.text).text)
            ) ++ tree.files.map(file => file.path.text -> Canonical.Hash.of(file.text.written).text)).sortBy(_._1)
            val manifest = Json.obj(
              "generator" -> PrettyJson.text(AgentGeneration.Version.text(AgentGeneration.pluginVersion)),
              "definitions" -> PrettyJson.text(tree.definitions.text),
              "generatedAt" -> PrettyJson.text(clock.instant().toString),
              "runtimes" -> PrettyJson.texts(tree.runtimes.map(_.name)),
              "files" -> Json.obj(hashes.map((path, hash) => path -> PrettyJson.text(hash))*)
            )
            for
              _ <- login
              _ <- root.write(manifestKey, Content.utf8(PrettyJson.written(manifest)))
            yield AgentTree.Written(
              tree.definitions,
              tree.runtimes,
              files = AgentTree.Count.of(tree.files.size),
              written = AgentTree.Count.of(changed.size),
              removed = AgentTree.Count.of(gone.size)
            )

  def checkedIn(root: Files^, tree: AgentTree, owned: Vector[Key]): Either[Problems, AgentTree.Written] =
    val located = tree.files.map(file => file -> Key.lift.parsed(file.path))
    NonEmptyVector.from(located.collect { case (file, Left(_)) => AgentTree.Refused.Unconfined(file.path) }) match
      case Some(unconfined) => Left(unconfined)
      case None             =>
        val files = located.collect { case (file, Right(key)) => key -> file }
        val changed = files.filterNot((key, file) => root.read(key).exists(_.text == file.text.written))
        val writes =
          changed.map((key, file) => root.write(key, Content.utf8(file.text.written)).left.map(_ => file.path))
        NonEmptyVector.from(writes.collect { case Left(path) => AgentTree.Refused.Unwritable(path) }) match
          case Some(unwritable) => Left(unwritable)
          case None             =>
            val produced = files.map(_._1).toSet
            val gone = owned.flatMap(directory => walked(root, directory)).filterNot(produced.contains)
            val removals = gone.map(key => root.delete(key))
            NonEmptyVector.from(removals.collect { case Left(problems) => problems.toVector }.flatten) match
              case Some(problems) => Left(problems)
              case None           =>
                Right(
                  AgentTree.Written(
                    tree.definitions,
                    tree.runtimes,
                    files = AgentTree.Count.of(tree.files.size),
                    written = AgentTree.Count.of(changed.size),
                    removed = AgentTree.Count.of(gone.size)
                  )
                )

  private def walked(root: Files^, directory: Key): Vector[Key] =
    root
      .list(directory)
      .toOption
      .toVector
      .flatten
      .flatMap(child => if root.plain(child) then Vector(child) else walked(root, child))

  private def manifestKey: Key = Key("manifest.json")

  private def listed(root: Files^): Vector[String] =
    root
      .read(manifestKey)
      .toOption
      .flatMap(content => Try(readFromString(content.text)(using JsonCodec.jsonValueCodec)).toOption)
      .flatMap(_.asObject)
      .flatMap(_("files"))
      .flatMap(_.asObject)
      .fold(Vector.empty[String])(_.keys)
