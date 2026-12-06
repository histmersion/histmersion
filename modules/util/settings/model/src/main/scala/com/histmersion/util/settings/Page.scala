package com.histmersion.util.settings

import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.Pure
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Locale

final case class Page(header: Page.Header, sections: Vector[Page.Section]) derives CanEqual

object Page:
  final case class Section(id: Setting.Section, doc: Option[Setting.Doc], readings: Vector[Setting.Reading])
      derives CanEqual

  final case class Header(file: File, setup: Setup, restart: Restart) derives CanEqual

  final case class File(
      path: Option[File.Path],
      presence: File.Presence,
      version: File.Version,
      unknown: Vector[File.Unknown]
  ) derives CanEqual

  object File:
    enum Unknown derives CanEqual:
      case OutsideRoot(key: Setting.Key)

      def sentence: Sentence = this match
        case OutsideRoot(key) =>
          Sentence.lift.carried(key).followedBy(" is no setting: it is ignored (settings go under histmersion { … })")

    type Path = Path.T
    object Path extends Newtype[String, Pure]

    type Version = Version.T
    object Version extends Newtype[String, Pure]:
      def missing: Version = Version("none")

    type Text = Text.T
    object Text extends Newtype[String, Pure]:
      extension (text: Text)
        def version: Version =
          val digest = MessageDigest.getInstance("SHA-256").digest(unwrap(text).getBytes(StandardCharsets.UTF_8))
          Version.lift.carried(
            carry(digest.map(byte => String.format(Locale.ROOT, "%02x", Integer.valueOf(byte & 0xff))).mkString)
          )

    enum Presence derives CanEqual:
      case Exists, Missing

    def absent: File = File(None, Presence.Missing, Version.missing, Vector.empty)

  type Sentence = Sentence.T
  object Sentence extends Newtype[String, Pure]:
    extension (sentence: Sentence)
      private[settings] def followedBy(rest: String): Sentence = carry(unwrap(sentence) + rest)
      private[settings] def joined(separator: String, next: Sentence): Sentence =
        carry(unwrap(sentence) + separator + unwrap(next))

  enum Setup derives CanEqual:
    case Due, Done

  enum Restart derives CanEqual:
    case Restartable, Manual

  def of(header: Header, catalogue: Catalogue, readings: Vector[Setting.Reading], within: Option[Setting.Key]): Page =
    val shown =
      readings.filter(reading => within.forall(prefix => reading.setting.key.under(prefix) == Setting.Placement.Inside))
    Page(
      header,
      shown
        .map(_.setting.section)
        .distinct
        .map(section => Section(section, catalogue.docs.get(section), shown.filter(_.setting.section == section)))
    )
