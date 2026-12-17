package com.histmersion
package domain.automation.worklists

import kernel.Newtype
import util.data.exchange.Bundle

import io.github.iltotore.iron.constraint.any.Pure

import java.time.LocalDate
import java.util.regex.Pattern

import scala.annotation.tailrec
import scala.util.Try

final case class QueueFile(list: QueueItem.List, entries: Vector[QueueFile.Entry]) derives CanEqual:
  def text: QueueFile.Text = QueueFile.Text.rendered(list, entries)

  def imported(removed: Vector[QueueItem.Id]): QueueFile.Imported =
    val notes = entries.filter(_.status == QueueItem.Status.Note)
    QueueFile.Imported(
      items = QueueFile.Count.of(entries.filterNot(_.status == QueueItem.Status.Note)),
      notes = QueueFile.Count.of(notes),
      replaced = QueueFile.Count.of(removed)
    )

object QueueFile:
  final case class Entry(
      text: QueueItem.Text,
      topic: Option[QueueItem.Topic],
      status: QueueItem.Status,
      createdAt: Option[Bundle.Time]
  ) derives CanEqual

  final case class Imported(items: Count, notes: Count, replaced: Count) derives CanEqual

  enum Mode derives CanEqual:
    case Replace, Merge

  type Count = Count.T
  object Count extends Newtype[Int, Pure]:
    def of[A](values: Vector[A]): Count = carry(values.size)

  def of(list: QueueItem.List, items: Vector[QueueItem]): QueueFile =
    QueueFile(
      list,
      items
        .filter(_.list == list)
        .sortBy(_.id)
        .map(item => Entry(item.text, item.topic, item.status, Some(item.createdAt)))
    )

  def parsed(list: QueueItem.List, text: Text): QueueFile = QueueFile(list, Text.entries(list, text))

  type Text = Text.T
  object Text extends Newtype[String, Pure]:
    private val Heading = """^(#{2,6})\s+(.*?)\s*$""".r
    private val Bold = """^(\*\*.+\*\*)\s*$""".r
    private val Check = """^\s*[-*]\s+\[([ xX])\]\s?(.*)$""".r
    private val Bullet = """^\s*[-*]\s+(.*)$""".r
    private val Dated = """^(\d{4}-\d{2}-\d{2}).*""".r
    private val Separator = " > "

    private def checkboxes(list: QueueItem.List): Boolean = list != QueueItem.List.Log

    private def written(text: QueueItem.Text): String = unwrap(lift.carried(text))

    private def itemText(text: String): QueueItem.Text = QueueItem.Text.lift.carried(carry(text))

    private def bolded(segment: String): Boolean = segment.startsWith("**") && segment.endsWith("**")

    private def topicOf(stack: Vector[String]): Option[QueueItem.Topic] =
      Option.when(stack.nonEmpty)(QueueItem.Topic.lift.carried(carry(stack.mkString(Separator))))

    private def path(topic: Option[QueueItem.Topic]): Vector[String] =
      topic
        .map(value => unwrap(lift.carried(value)).split(Pattern.quote(Separator), -1).toVector.flatMap(Option(_)))
        .toVector
        .flatten
        .filter(_.nonEmpty)

    private def dated(stack: Vector[String]): Option[Bundle.Time] =
      stack.headOption.flatMap {
        case Dated(day: String) => Try(LocalDate.parse(day)).toOption.map(Bundle.Time.startOf)
        case _                  => None
      }

    private def trimmed(lines: Vector[String]): Vector[String] =
      lines.dropWhile(_.trim.isEmpty).reverse.dropWhile(_.trim.isEmpty).reverse

    private def flushed(stack: Vector[String], note: Vector[String], last: Option[Entry], out: Vector[Entry]) =
      val items = out ++ last
      val lines = trimmed(note)
      if lines.isEmpty then items
      else items :+ Entry(itemText(lines.mkString("\n")), topicOf(stack), QueueItem.Status.Note, None)

    private def pushed(stack: Vector[String], segment: String, index: Int): Vector[String] =
      stack.take(index.min(stack.length)) :+ segment

    private def continuedBy(entry: Entry, line: String): Entry =
      Entry(itemText(written(entry.text) + "\n" + line), entry.topic, entry.status, entry.createdAt)

    @tailrec private def read(
        lines: List[String],
        boxed: Boolean,
        stack: Vector[String],
        note: Vector[String],
        last: Option[Entry],
        out: Vector[Entry]
    ): Vector[Entry] = lines match
      case Nil          => flushed(stack = stack, note = note, last = last, out = out)
      case line :: rest =>
        lazy val done = flushed(stack = stack, note = note, last = last, out = out)
        line match
          case Heading(hashes: String, title: String) =>
            read(
              rest,
              boxed,
              stack = pushed(stack, title, hashes.length - 2),
              note = Vector.empty,
              last = None,
              out = done
            )
          case Bold(bold: String) =>
            val depth = if stack.lastOption.exists(bolded) then stack.length - 1 else stack.length
            read(rest, boxed, stack = pushed(stack, bold, depth), note = Vector.empty, last = None, out = done)
          case Check(box: String, body: String) if boxed =>
            val status = if box.trim.isEmpty then QueueItem.Status.Open else QueueItem.Status.Done
            val entry = Entry(itemText(body), topicOf(stack), status, None)
            read(rest, boxed, stack = stack, note = Vector.empty, last = Some(entry), out = done)
          case Bullet(body: String) if !boxed =>
            val entry = Entry(itemText(body), topicOf(stack), QueueItem.Status.Open, dated(stack))
            read(rest, boxed, stack = stack, note = Vector.empty, last = Some(entry), out = done)
          case continued if last.isDefined && continued.nonEmpty && continued.head.isWhitespace =>
            read(rest, boxed, stack = stack, note = note, last = last.map(continuedBy(_, continued)), out = out)
          case other =>
            read(rest, boxed, stack = stack, note = note :+ other, last = None, out = out ++ last)

    private[QueueFile] def entries(list: QueueItem.List, text: Text): Vector[Entry] =
      read(
        unwrap(text).linesIterator.toList,
        checkboxes(list),
        stack = Vector.empty,
        note = Vector.empty,
        last = None,
        out = Vector.empty
      )

    private enum Block derives CanEqual:
      case Heading(line: String)
      case Item(line: String)
      case Note(line: String)

    private def line(block: Block): String = block match
      case Block.Heading(text) => text
      case Block.Item(text)    => text
      case Block.Note(text)    => text

    private def opening(list: QueueItem.List): String = list match
      case QueueItem.List.Acquire =>
        "# 📥 ACQUIRE — the acquisition queue\n\nWhat to buy / borrow / download → Calibre. " +
          "`[ ]` = to get · `[x]` = done.\n\n---"
      case QueueItem.List.Tasks =>
        "# 🛠️ TASKS — the agent's backlog\n\nWhat is left to do. `[ ]` = open · `[x]` = done.\n\n---"
      case QueueItem.List.Log =>
        "# 📓 LOG — project worklog\n\nWhat was done and when, newest first.\n\n---"

    private def headings(previous: Vector[String], next: Vector[String]): Vector[Block] =
      if next.isEmpty then Vector.empty
      else
        val from = next.indices.find(index => !previous.lift(index).contains(next(index))).getOrElse(next.length - 1)
        (from until next.length).toVector.map { index =>
          val segment = next(index)
          if bolded(segment) then Block.Heading(segment) else Block.Heading(s"${"#" * (index + 2)} $segment")
        }

    private def bullet(list: QueueItem.List, entry: Entry): String =
      val marker =
        if !checkboxes(list) then "- " else if entry.status == QueueItem.Status.Done then "- [x] " else "- [ ] "
      marker + written(entry.text).linesIterator.mkString("\n")

    private def separator(previous: Option[Block], block: Block): String = (previous, block) match
      case (None, _)                                  => ""
      case (Some(Block.Heading(_)), Block.Heading(_)) => "\n\n"
      case (Some(Block.Heading(_)), _)                => "\n"
      case (Some(Block.Item(_)), Block.Item(_))       => "\n"
      case _                                          => "\n\n"

    private def joined(blocks: Vector[Block]): String =
      blocks.zipWithIndex.map((block, index) => separator(blocks.lift(index - 1), block) + line(block)).mkString + "\n"

    private def earlier(
        list: QueueItem.List
    )(left: Vector[(Entry, Int)], right: Vector[(Entry, Int)]): Boolean =
      val first = (members: Vector[(Entry, Int)]) => members.map(_._2).min
      val latest = (members: Vector[(Entry, Int)]) => members.flatMap(_._1.createdAt).maxOption
      if checkboxes(list) then first(left) < first(right)
      else
        (latest(left), latest(right)) match
          case (Some(a), Some(b)) if a != b => summon[Ordering[Bundle.Time]].gt(a, b)
          case (Some(_), None)              => true
          case (None, Some(_))              => false
          case _                            => first(left) < first(right)

    private[QueueFile] def rendered(list: QueueItem.List, entries: Vector[Entry]): Text =
      val numbered = entries.zipWithIndex
      val (preamble, rest) = numbered.partition(_._1.topic.isEmpty)
      val topics: Vector[Option[QueueItem.Topic]] = rest.map(_._1.topic).distinct
      val grouped: Vector[(Option[QueueItem.Topic], Vector[(Entry, Int)])] =
        topics.map(topic => topic -> rest.filter(_._1.topic == topic))
      val groups: Vector[(Vector[String], Vector[Entry])] = grouped
        .sortWith((one, other) => earlier(list)(left = one._2, right = other._2))
        .map(group => path(group._1) -> group._2.map(_._1))
      val head = preamble.sortBy(_._2).map(member => written(member._1.text)).filter(_.trim.nonEmpty)
      val start = if head.isEmpty then Vector(Block.Note(opening(list))) else head.map(Block.Note(_))
      carry(joined(laid(groups.toList, list, previous = Vector.empty, blocks = start)))

    @tailrec private def laid(
        groups: List[(Vector[String], Vector[Entry])],
        list: QueueItem.List,
        previous: Vector[String],
        blocks: Vector[Block]
    ): Vector[Block] = groups match
      case Nil                         => blocks
      case (segments, members) :: rest =>
        val items = members.map(entry =>
          if entry.status == QueueItem.Status.Note then Block.Note(written(entry.text))
          else Block.Item(bullet(list, entry))
        )
        laid(
          rest,
          list,
          previous = segments,
          blocks = blocks ++ headings(previous = previous, next = segments) ++ items
        )
