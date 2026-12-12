package com.histmersion.util.plugins.guard

import com.histmersion.domain.kernel.entity.IdSource
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.plugin.api.{Files, Plugin, Settings}
import com.histmersion.util.plugins.Grants
import com.histmersion.util.storage.{Content, Files as Storage, Key, Location, Root, StorageProblem}

final class GrantedFiles(grants: Grants, settings: Settings, names: IdSource) extends Files:
  def read(root: Files.Root, path: Files.Path): Either[Plugin.Failure, Files.Content] =
    within(root, path)((folder, key) => folder.read(key)).map(content => Files.Content.of(content.toBytes))

  def readable(root: Files.Root, path: Files.Path): Either[Plugin.Failure, Unit] =
    within(root, path)((folder, key) => folder.readable(key))

  def write(root: Files.Root, path: Files.Path, content: Files.Content): Either[Plugin.Failure, Unit] =
    within(root, path)((folder, key) => folder.write(key, Content.of(content.plain)))

  def list(root: Files.Root, path: Files.Path): Either[Plugin.Failure, Vector[Files.Path]] =
    within(root, path)((folder, key) => folder.list(key)).map(_.map(Files.Path.lift.carried(_)))

  def staged[A](root: Files.Root, name: Files.Path, content: Files.Content)(
      use: Files.Staged => Either[Plugin.Failure, A]
  ): Either[Plugin.Failure, A] =
    for
      leaf <- GrantedFiles.key(name)
      _ <- Either.cond(leaf.segments.size == 1, (), GrantedFiles.invalidPath)
      directory <- located(root)
      folder <- Storage.existing(Location.PluginRoot, directory).left.map(GrantedFiles.unmounted(root, _))
      temporary <- GrantedFiles.key(Files.Path.of(s".histmersion-${names.next[Files.Staged]().toString}"))
      key = temporary / leaf
      answer <-
        try
          val base = Files.Staged.lift.rewrapped(directory).plain.stripSuffix("/")
          val relative = Files.Path.lift.carried(key).plain
          folder
            .write(key, Content.of(content.plain))
            .left
            .map(GrantedFiles.failure)
            .flatMap(_ => use(Files.Staged.of(s"$base/$relative")))
        finally
          val _ = folder.delete(temporary)
    yield answer

  private def within[A](root: Files.Root, path: Files.Path)(
      work: (Storage^, Key) => Either[Problems, A]
  ): Either[Plugin.Failure, A] =
    for
      key <- GrantedFiles.key(path)
      directory <- located(root)
      answer <- Storage.existing(Location.PluginRoot, directory) match
        case Left(problems) => Left(GrantedFiles.unmounted(root, problems))
        case Right(folder)  => work(folder, key).left.map(GrantedFiles.failure)
    yield answer

  private def located(root: Files.Root): Either[Plugin.Failure, Root] =
    grants.opens(root) match
      case Grants.Lent.Withheld => Left(GrantedFiles.ungranted)
      case Grants.Lent.Granted  =>
        settings
          .text(Settings.Key.lift.rewrapped(root))
          .flatMap(_.toRight(Plugin.Failure.Invalid(Plugin.Failure.Field.lift.rewrapped(root))))
          .map(Root.lift.rewrapped(_))

object GrantedFiles:
  private def ungranted: Plugin.Failure = Plugin.Failure.Broken(Plugin.Failure.Breakage.Ungranted)

  private def invalidPath: Plugin.Failure = Plugin.Failure.Invalid(Plugin.Failure.Field("path"))

  private def key(path: Files.Path): Either[Plugin.Failure, Key] = Key.lift.parsed(path).left.map(_ => invalidPath)

  private def unmounted(root: Files.Root, problems: Problems): Plugin.Failure =
    problems.head match
      case StorageProblem.Absent(_, _) => Plugin.Failure.Invalid(Plugin.Failure.Field.lift.rewrapped(root))
      case _                           => failure(problems)

  private def failure(problems: Problems): Plugin.Failure =
    problems.head match
      case StorageProblem.Missing(_, _)                                       => Plugin.Failure.NotFound
      case StorageProblem.NotAFile(_, _) | StorageProblem.Linked(_, _)        => invalidPath
      case StorageProblem.Unmounted(_, _, _) | StorageProblem.Failed(_, _, _) => Plugin.Failure.Unreachable
      case _ => Plugin.Failure.Broken(Plugin.Failure.Breakage.Garbled)
