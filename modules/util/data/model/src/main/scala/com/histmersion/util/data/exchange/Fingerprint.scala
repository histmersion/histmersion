package com.histmersion
package util.data.exchange

import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

import java.text.Normalizer
import java.util.Locale

type Fingerprint = Fingerprint.T

object Fingerprint extends Newtype[String, Pure]:
  type Text = Text.T
  object Text extends Newtype[String, Pure]:
    def folded(text: Text): Text =
      val latin = Normalizer.normalize(unwrap(text), Normalizer.Form.NFD).flatMap {
        case 'ß' | 'ẞ'                                     => "ss"
        case 'ł' | 'Ł'                                     => "l"
        case 'ø' | 'Ø'                                     => "o"
        case 'þ' | 'Þ'                                     => "th"
        case 'æ' | 'Æ'                                     => "ae"
        case 'œ' | 'Œ'                                     => "oe"
        case 'ð' | 'Ð'                                     => "d"
        case 'đ' | 'Đ'                                     => "d"
        case 'ħ' | 'Ħ'                                     => "h"
        case 'ı'                                           => "i"
        case 'ĸ'                                           => "q"
        case 'ŀ' | 'Ŀ'                                     => "l"
        case 'ŋ' | 'Ŋ'                                     => "n"
        case 'ſ'                                           => "s"
        case 'ƀ' | 'Ɓ' | 'Ƀ'                               => "b"
        case 'ƈ' | 'Ƈ' | 'Ȼ' | 'ȼ'                         => "c"
        case 'Ɖ' | 'Ɗ' | 'ȡ'                               => "d"
        case 'ƒ' | 'Ƒ'                                     => "f"
        case 'Ɨ'                                           => "i"
        case 'ƙ' | 'Ƙ'                                     => "k"
        case 'ƚ' | 'ȴ' | 'Ƚ'                               => "l"
        case 'ƞ' | 'Ɲ' | 'ŉ' | 'ȵ'                         => "n"
        case 'Ɵ'                                           => "o"
        case 'ƥ' | 'Ƥ'                                     => "p"
        case 'ƫ' | 'ƭ' | 'Ƭ' | 'Ʈ' | 'ŧ' | 'Ŧ' | 'ȶ' | 'Ⱦ' => "t"
        case 'Ʋ'                                           => "v"
        case 'ƴ' | 'Ƴ'                                     => "y"
        case 'ƶ' | 'Ƶ' | 'ȥ' | 'Ȥ' | 'ɀ'                   => "z"
        case 'ǝ'                                           => "e"
        case 'ǥ' | 'Ǥ'                                     => "g"
        case 'ȷ' | 'ɉ' | 'Ɉ'                               => "j"
        case 'Ⱥ'                                           => "a"
        case 'ȿ' | 'ẜ' | 'ẝ'                               => "s"
        case 'Ʉ'                                           => "u"
        case 'Ɇ' | 'ɇ'                                     => "e"
        case 'Ɍ' | 'ɍ'                                     => "r"
        case 'Ɏ' | 'ɏ'                                     => "y"
        case 'Ĳ' | 'ĳ'                                     => "ij"
        case 'Ǆ' | 'ǅ' | 'ǆ' | 'Ǳ' | 'ǲ' | 'ǳ'             => "dz"
        case 'Ǉ' | 'ǈ' | 'ǉ'                               => "lj"
        case 'Ǌ' | 'ǋ' | 'ǌ'                               => "nj"
        case 'Ỻ' | 'ỻ'                                     => "ll"
        case '\u02bf' | '\u02be'                           => ""
        case '’' | '‘'                                     => "'"
        case character                                     => character.toString
      }
      carry(Normalizer.normalize(latin, Normalizer.Form.NFD).replaceAll("\\p{M}+", "").toLowerCase(Locale.ROOT))

    def tokens(text: Text): Vector[Text] =
      unwrap(folded(text)).split("[^\\p{L}\\p{N}]+").iterator.filter(_.nonEmpty).map(carry).toVector

    def significant(text: Text): Set[Text] =
      val omitted = Set(
        "a",
        "an",
        "the",
        "of",
        "and",
        "or",
        "in",
        "on",
        "at",
        "to",
        "for",
        "from",
        "by",
        "with",
        "as",
        "into",
        "its",
        "their",
        "his",
        "her",
        "is",
        "are",
        "be",
        "was",
        "le",
        "la",
        "les",
        "de",
        "des",
        "du",
        "del",
        "della",
        "der",
        "die",
        "das",
        "den",
        "und",
        "von",
        "zu",
        "et",
        "el",
        "los",
        "las",
        "il",
        "un",
        "une",
        "ein",
        "eine",
        "y",
        "e"
      )
      tokens(text).filterNot(word => omitted(unwrap(word))).toSet

    def fingerprint(text: Text): Option[Fingerprint] =
      val words = tokens(text)
      Option.when(words.nonEmpty)(Fingerprint.lift.carried(carry(words.map(unwrap).distinct.sorted.mkString(" "))))

    def present(text: Text): Option[Text] = Option.when(unwrap(text).trim.nonEmpty)(carry(unwrap(text).trim))

    def concatenated(left: Text, right: Text): Text = carry(unwrap(left).trim + "\n\n" + unwrap(right).trim)

    def richer(left: Text, right: Text): Text =
      def rank(text: Text): (Int, Int, Int, Int) =
        val written = unwrap(text)
        (tokens(text).size, written.count(c => c.isLetter && c > 127), written.count(_.isUpper), written.length)
      if summon[Ordering[(Int, Int, Int, Int)]].gt(rank(right), rank(left)) then right else left

    def authors(left: Vector[Text], right: Vector[Text]): Vector[Text] =
      def rank(names: Vector[Text]): (Int, Int, Int) =
        val initials = names.map { name =>
          val parts = unwrap(name).split(",").toVector.map(_.trim).filter(_.nonEmpty)
          val ordered = parts match
            case _ +: rest if rest.exists(part => tokens(carry(part)).nonEmpty) =>
              rest
                .flatMap(part => tokens(carry(part)))
                .filterNot(word =>
                  unwrap(word).forall(_.isDigit) || Set("jr", "sr", "ii", "iii", "iv").contains(unwrap(word))
                )
            case _ =>
              val words = tokens(name).filterNot(word =>
                unwrap(word).forall(_.isDigit) || Set("jr", "sr", "ii", "iii", "iv").contains(unwrap(word))
              )
              val front = words.dropRight(1)
              front.reverse
                .dropWhile(word =>
                  Set(
                    "van",
                    "von",
                    "der",
                    "den",
                    "de",
                    "del",
                    "della",
                    "di",
                    "da",
                    "du",
                    "la",
                    "le",
                    "ter",
                    "ten",
                    "bin",
                    "ibn",
                    "al",
                    "el",
                    "dos",
                    "das",
                    "zu",
                    "vom",
                    "st"
                  ).contains(unwrap(word))
                )
                .reverse
          ordered.map(word => unwrap(word).length).sum
        }.sum
        (names.size, initials, names.map(name => unwrap(name).count(c => c.isLetter && c > 127)).sum)
      if summon[Ordering[(Int, Int, Int)]].gt(rank(right), rank(left)) then right else left

    def names(left: Vector[Text], right: Vector[Text]): Vector[Text] =
      (left ++ right).distinctBy(text => folded(carry(unwrap(text).trim)))

    def tags(left: Vector[Text], right: Vector[Text]): Vector[Text] =
      (left ++ right).distinctBy(text =>
        carry(
          unwrap(text).trim
            .toLowerCase(Locale.ROOT)
            .replaceAll("[\\s-]+", "_")
            .replaceAll("_+", "_")
            .stripPrefix("_")
            .stripSuffix("_")
        )
      )

  def of(text: Text): Option[Fingerprint] =
    Text.fingerprint(text)
