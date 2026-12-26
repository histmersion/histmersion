package com.histmersion
package util.data.maintenance

import domain.kernel.capability.Io
import domain.kernel.problem.Problems
import kernel.Newtype
import util.nonempty.NonEmptyVector
import util.process.{Argument, ExitCode, Processes, ProcessSession, Tool}
import util.storage.{Content, Files, Key}

import io.github.iltotore.iron.constraint.any.Pure

import java.nio.charset.StandardCharsets.UTF_8

import scala.annotation.tailrec
import scala.math.max

final class StoredRelocation(files: Files, processes: Processes, signer: Tool, mode: Relocation.Mode) extends Io:
  private def marker: Key = Key(".prefix")

  def relocate(): Either[Problems, Option[Relocation.Report]] =
    files.stat(marker).flatMap {
      case None                            => Right(None)
      case Some(_) if !files.plain(marker) => Left(NonEmptyVector.one(Relocation.Refused.InvalidMarker))
      case Some(_)                         =>
        files.read(marker).flatMap { content =>
          StoredRelocation.Prefix.read(content).left.map(NonEmptyVector.one(_)).flatMap {
            case None           => Right(None)
            case Some(previous) =>
              val current = StoredRelocation.Prefix.lift.carried(files.path(Key.Root))
              if previous == current then Right(None)
              else
                for
                  roots <- files.list(Key.Root)
                  keys <- walked(pending = roots.toList, found = Nil)
                  reports <- relocatedAll(
                    keys.filter(_ != marker),
                    previous = previous,
                    current = current,
                    done = Nil
                  )
                  _ <- files.write(marker, StoredRelocation.Prefix.content(current))
                yield Some(Relocation.Report.total(reports))
          }
        }
    }

  @tailrec private def walked(pending: List[Key], found: List[Key]): Either[Problems, List[Key]] =
    pending match
      case Nil                               => Right(found.reverse)
      case key :: rest if files.plain(key)   => walked(pending = rest, found = key :: found)
      case key :: rest if !files.exists(key) => walked(pending = rest, found = found)
      case key :: rest                       =>
        files.list(key) match
          case Left(problems)  => Left(problems)
          case Right(children) => walked(pending = children.toList ++ rest, found = found)

  @tailrec private def relocatedAll(
      pending: List[Key],
      previous: StoredRelocation.Prefix,
      current: StoredRelocation.Prefix,
      done: List[Relocation.Report]
  ): Either[Problems, Vector[Relocation.Report]] =
    pending match
      case Nil         => Right(done.reverse.toVector)
      case key :: rest =>
        relocated(key, previous = previous, current = current) match
          case Left(problems) => Left(problems)
          case Right(report)  => relocatedAll(rest, previous = previous, current = current, done = report :: done)

  private def relocated(
      key: Key,
      previous: StoredRelocation.Prefix,
      current: StoredRelocation.Prefix
  ): Either[Problems, Relocation.Report] =
    files.read(key).flatMap { content =>
      val patched = StoredRelocation.Prefix.patch(content, from = previous, to = current)
      val output = patched.fold(content)(_._1)
      val written = patched.fold[Either[Problems, Unit]](Right(()))(_ => files.write(key, output))
      val signing = mode == Relocation.Mode.MacOs && StoredRelocation.machO(output) &&
        (patched.nonEmpty || StoredRelocation.Prefix.contains(output, current))
      for
        _ <- written
        _ <- if signing then signed(key) else Right(())
      yield Relocation.Report(
        if patched.nonEmpty then Relocation.Files(1) else Relocation.Files(0),
        if signing then Relocation.Signed(1) else Relocation.Signed(0),
        patched.fold(Relocation.TooLong(0))(_._2)
      )
    }

  private def signed(key: Key): Either[Problems, Unit] = processes.session(signer) {
    summon[ProcessSession]
      .run(Vector(Argument("--force"), Argument("--sign"), Argument("-"), Argument.lift.carried(files.path(key))))
      .flatMap(ran =>
        if ran.exit == ExitCode.Success then Right(())
        else Left(NonEmptyVector.one(Relocation.Refused.SigningFailed(ran.exit)))
      )
  }

object StoredRelocation:
  private def machO(content: Content): Boolean =
    val header = content.toBytes.iterator.take(4).map(_ & 0xff).toVector
    header == Vector(0xcf, 0xfa, 0xed, 0xfe) || header == Vector(0xca, 0xfe, 0xba, 0xbe)

  private type Prefix = Prefix.T
  private object Prefix extends Newtype[String, Pure]:
    def read(content: Content): Either[Relocation.Refused, Option[Prefix]] =
      if content.text.contains('\u0000') then Left(Relocation.Refused.InvalidMarker)
      else Right(Some(content.text.trim).filter(_.nonEmpty).map(carry))

    def content(prefix: Prefix): Content = Content.utf8(unwrap(prefix))

    def contains(content: Content, prefix: Prefix): Boolean =
      indexOf(bytes = Array.from(content.toBytes), pattern = unwrap(prefix).getBytes(UTF_8), from = 0) >= 0

    def patch(content: Content, from: Prefix, to: Prefix): Option[(Content, Relocation.TooLong)] =
      val original = Array.from(content.toBytes)
      val pattern = unwrap(from).getBytes(UTF_8)
      val replacement = unwrap(to).getBytes(UTF_8)
      if indexOf(bytes = original, pattern = pattern, from = 0) < 0 then None
      else if !original.contains(0.toByte) then
        Some((Content.utf8(content.text.replace(unwrap(from), unwrap(to))), Relocation.TooLong(0)))
      else
        val output = original.clone()
        var skipped = 0
        var at = indexOf(bytes = output, pattern = pattern, from = 0)
        while at >= 0 do
          var start = at
          while start > 0 && output(start - 1) != 0 do start -= 1
          var end = at
          while end < output.length && output(end) != 0 do end += 1
          var after = end
          while after < output.length && output(after) == 0 do after += 1
          val replaced = replace(bytes = output.slice(start, end), pattern = pattern, replacement = replacement)
          if replaced.length < after - start then
            Array.copy(replaced, 0, output, start, replaced.length)
            var cleared = start + replaced.length
            while cleared < after do
              output(cleared) = 0.toByte
              cleared += 1
          else skipped += 1
          at = indexOf(bytes = output, pattern = pattern, from = max(after, end + 1))
        Some((Content.from(output.iterator), Relocation.TooLong.counted(skipped)))

    private def indexOf(bytes: Array[Byte], pattern: Array[Byte], from: Int): Int =
      var at = max(0, from)
      while pattern.nonEmpty && at <= bytes.length - pattern.length do
        if bytes(at) == pattern(0) && matches(bytes = bytes, pattern = pattern, at = at) then return at
        at += 1
      -1

    private def replace(bytes: Array[Byte], pattern: Array[Byte], replacement: Array[Byte]): Array[Byte] =
      val output = Vector.newBuilder[Byte]
      var at = 0
      while at < bytes.length do
        if pattern.nonEmpty && at <= bytes.length - pattern.length &&
          matches(bytes = bytes, pattern = pattern, at = at)
        then
          output ++= replacement
          at += pattern.length
        else
          output += bytes(at)
          at += 1
      output.result().toArray

    private def matches(bytes: Array[Byte], pattern: Array[Byte], at: Int): Boolean =
      var index = 0
      while index < pattern.length && bytes(at + index) == pattern(index) do index += 1
      index == pattern.length
