package com.histmersion
package util.log

import domain.kernel.problem.Problems
import util.log.LogService.Event
import util.log.LogService.Event.Page
import util.log.stored.StoredEvent
import util.nonempty.NonEmptyVector
import util.storage.{Content, Files, Key}

import scala.annotation.tailrec

final class JournalFiles(files: Files) extends Event.Journal:
  def append(events: Vector[Event]): Either[Problems, Unit] =
    val names = events.map(JournalFiles.nameOf).distinct.sorted
    @tailrec def loop(rest: List[Event.Journal.Name]): Either[Problems, Unit] = rest match
      case Nil            => Right(())
      case name :: others =>
        val group = events.filter(event => JournalFiles.nameOf(event) == name)
        JournalFiles.key(name) match
          case Left(problems) => Left(problems)
          case Right(at)      =>
            files.append(at, JournalFiles.lines(group)) match
              case Left(problems) => Left(problems)
              case Right(())      => loop(others)
    loop(names.toList)

  def page(query: Query): Either[Problems, Page] =
    listed match
      case Left(problems) => Left(problems)
      case Right(names)   =>
        val days = names.flatMap(_.day).distinct.sorted.reverse.filter(query.mayHold)
        @tailrec def loop(rest: List[Event.Day], found: Vector[Event]): Vector[Event] = rest match
          case day :: older if found.size <= Query.Limit.rowsOf(query.limit) =>
            loop(older, found ++ names.filter(_.day.contains(day)).flatMap(read).filter(query.admits))
          case _ => found
        Right(query.page(loop(days.toList, Vector.empty), Page.Origin.File))

  def first(subject: Event.Subject): Either[Problems, Option[Event]] =
    listed match
      case Left(problems) => Left(problems)
      case Right(names)   =>
        val days = names.flatMap(_.day).distinct.sorted
        @tailrec def loop(rest: List[Event.Day]): Option[Event] = rest match
          case Nil          => None
          case day :: later =>
            val found = names
              .filter(_.day.contains(day))
              .flatMap(read)
              .filter(_.subjects.contains(subject))
              .sorted(using Query.newestFirst.reverse)
              .headOption
            if found.isDefined then found else loop(later)
        Right(loop(days.toList))

  def prune(retention: Retention, now: Event.At): Either[Problems, Event.Count] =
    listed match
      case Left(problems) => Left(problems)
      case Right(names)   =>
        val expired = names.filter(_.expired(retention, now))
        val kept = names.filterNot(expired.contains).sortBy(_.day)
        deleted(expired) match
          case Left(problems) => Left(problems)
          case Right(())      =>
            sized(kept) match
              case Left(problems) => Left(problems)
              case Right(sizes)   =>
                val over = JournalFiles.oldestOver(sizes, retention.largest, now.day)
                deleted(over).map(_ => Event.Count.sizeOf(expired ++ over))

  private def listed: Either[Problems, Vector[Event.Journal.Name]] =
    files.list(Key.Root) match
      case Left(problems) => Left(problems)
      case Right(keys)    => Right(keys.map(JournalFiles.named).filter(_.day.isDefined))

  private def read(name: Event.Journal.Name): Vector[Event] =
    JournalFiles.key(name) match
      case Left(_)   => Vector.empty
      case Right(at) =>
        files.read(at) match
          case Left(_)        => Vector.empty
          case Right(content) => JournalFiles.events(content)

  private def deleted(names: Vector[Event.Journal.Name]): Either[Problems, Unit] =
    @tailrec def loop(rest: List[Event.Journal.Name]): Either[Problems, Unit] = rest match
      case Nil            => Right(())
      case name :: others =>
        JournalFiles.key(name) match
          case Left(problems) => Left(problems)
          case Right(at)      =>
            files.delete(at) match
              case Left(problems) => Left(problems)
              case Right(())      => loop(others)
    loop(names.toList)

  private def sized(
      names: Vector[Event.Journal.Name]
  ): Either[Problems, Vector[(Event.Journal.Name, Retention.Bytes)]] =
    @tailrec def loop(
        rest: List[Event.Journal.Name],
        found: Vector[(Event.Journal.Name, Retention.Bytes)]
    ): Either[Problems, Vector[(Event.Journal.Name, Retention.Bytes)]] = rest match
      case Nil            => Right(found)
      case name :: others =>
        JournalFiles.key(name) match
          case Left(problems) => Left(problems)
          case Right(at)      =>
            files.stat(at) match
              case Left(problems) => Left(problems)
              case Right(stat)    => loop(others, found :+ (name -> JournalFiles.bytesOf(stat)))
    loop(names.toList, Vector.empty)

object JournalFiles:
  def oldestOver(
      sizes: Vector[(Event.Journal.Name, Retention.Bytes)],
      largest: Retention.Bytes,
      today: Event.Day
  ): Vector[Event.Journal.Name] =
    @tailrec def loop(
        rest: List[(Event.Journal.Name, Retention.Bytes)],
        total: Long,
        gone: Vector[Event.Journal.Name]
    ): Vector[Event.Journal.Name] = rest match
      case (name, bytes) :: newer if total > Retention.Bytes.counted(largest) && !name.day.contains(today) =>
        loop(newer, total - Retention.Bytes.counted(bytes), gone :+ name)
      case _ => gone
    loop(sizes.toList, sizes.map((_, bytes) => Retention.Bytes.counted(bytes)).sum, Vector.empty)

  def lines(events: Vector[Event]): Content = Content.utf8(events.map(StoredEvent.written).mkString("", "\n", "\n"))

  def events(content: Content): Vector[Event] =
    content.text.split('\n').toVector.map(_.trim).filter(_.nonEmpty).flatMap(StoredEvent.read)

  private def nameOf(event: Event): Event.Journal.Name = Event.Journal.Name.of(event.keeping, event.at.day)

  private def named(key: Key): Event.Journal.Name = Event.Journal.Name.lift.carried(key.name)

  private def bytesOf(stat: Option[Files.Stat]): Retention.Bytes =
    stat.fold(Retention.Bytes.of(0L))(found => Retention.Bytes.lift.carried(found.size))

  private def key(name: Event.Journal.Name): Either[Problems, Key] =
    Key.lift.parsed(name).left.map(_ => NonEmptyVector.one(LogProblem.Unnamed(name)))
