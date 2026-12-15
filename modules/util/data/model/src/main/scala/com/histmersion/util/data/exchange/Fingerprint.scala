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
    def mainTitle(text: Text): Text =
      val value = unwrap(text)
      val cuts = Vector(":", " - ", " — ", " – ", ". ", "? ").map(value.indexOf).filter(_ > 0)
      carry(cuts.minOption.fold(value)(value.take).trim)

    def words(text: Text): Text = carry(tokens(text).map(unwrap).mkString(" "))

    def titleKey(text: Text): Text =
      val leading = tokens(mainTitle(text)).filter(significant(mainTitle(text))).take(3)
      carry(leading.map(unwrap).sorted.mkString(" "))

    def surnameKeys(text: Text): Set[Text] =
      person(text).toSet.flatMap(value => Set(carry(value.surname.map(unwrap).mkString), value.surname.last))

    def authorsAgreement(left: Vector[Text], right: Vector[Text]): AuthorAgreement =
      val ours = left.flatMap(person)
      val theirs = right.flatMap(person)
      if ours.isEmpty || theirs.isEmpty then AuthorAgreement.Unknown
      else
        @scala.annotation.tailrec
        def matched(rest: List[Person], available: Vector[Person], count: Int): Int = rest match
          case Nil          => count
          case head :: tail =>
            val index = available.indexWhere(other => samePerson(one = head, other = other))
            if index < 0 then matched(tail, available, count)
            else matched(tail, available.patch(index, Vector.empty, 1), count + 1)
        val count = matched(ours.toList, theirs, 0)
        if count == ours.size && count == theirs.size then AuthorAgreement.Same
        else if ours.headOption.zip(theirs.headOption).exists((one, other) => samePerson(one = one, other = other)) then
          AuthorAgreement.FirstAuthor
        else if count == 0 then AuthorAgreement.Disjoint
        else AuthorAgreement.Overlap

    def jaccard(left: Set[Text], right: Set[Text]): Similarity =
      Similarity.of(if left.isEmpty && right.isEmpty then 1d
      else left.intersect(right).size.toDouble / left.union(right).size)

    def jaroWinkler(left: Text, right: Text): Similarity =
      val one = unwrap(words(left))
      val other = unwrap(words(right))
      val score =
        if one == other then 1d
        else if one.isEmpty || other.isEmpty then 0d
        else
          val distance = (one.length.max(other.length) / 2 - 1).max(0)
          val usedOne = Array.fill(one.length)(false)
          val usedOther = Array.fill(other.length)(false)
          var count = 0
          one.indices.foreach { index =>
            val start = (index - distance).max(0)
            val end = (index + distance + 1).min(other.length)
            (start until end).find(at => !usedOther(at) && one(index) == other(at)).foreach { at =>
              usedOne(index) = true
              usedOther(at) = true
              count += 1
            }
          }
          if count == 0 then 0d
          else
            val a = one.indices.filter(usedOne(_)).map(one(_))
            val b = other.indices.filter(usedOther(_)).map(other(_))
            val transpositions = a.zip(b).count((x, y) => x != y) / 2d
            val size = count.toDouble
            val jaro = (size / one.length + size / other.length + (size - transpositions) / size) / 3d
            val prefix = one.zip(other).take(4).takeWhile((x, y) => x == y).size
            jaro + prefix * 0.1d * (1d - jaro)
      Similarity.of(score)

    private def person(text: Text): Option[Person] =
      val particles = Set(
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
      )
      def parts(value: Text): Vector[Text] = tokens(value).filterNot(word =>
        unwrap(word).forall(_.isDigit) || Set("jr", "sr", "ii", "iii", "iv")(unwrap(word))
      )
      val commas = unwrap(text).split(",").toVector.map(_.trim).filter(_.nonEmpty).map(carry)
      commas match
        case first +: rest if rest.exists(value => parts(value).nonEmpty) =>
          val surname = parts(first)
          Option.when(surname.nonEmpty)(Person(surname = surname, givenNames = rest.flatMap(parts), Surname.Known))
        case _ =>
          val all = parts(text)
          all.lastOption.map { last =>
            val prefix = all.dropRight(1).reverse.takeWhile(word => particles(unwrap(word))).reverse
            Person(
              surname = prefix :+ last,
              givenNames = all.dropRight(prefix.size + 1),
              if all.size == 1 then Surname.Known else Surname.Guessed
            )
          }

    private def samePerson(one: Person, other: Person): Boolean =
      def alternatives(person: Person): Vector[Person] = person.certainty match
        case Surname.Known   => Vector(person)
        case Surname.Guessed =>
          val all = person.givenNames ++ person.surname
          (1 to all.size).toVector.map(size =>
            Person(surname = all.takeRight(size), givenNames = all.dropRight(size), Surname.Known)
          )
      alternatives(one).exists { candidate =>
        alternatives(other).exists { offered =>
          candidate.surname.map(unwrap).mkString == offered.surname.map(unwrap).mkString &&
          candidate.givenNames.zip(offered.givenNames).forall { (a, b) =>
            val x = unwrap(a)
            val y = unwrap(b)
            x.headOption == y.headOption && (x.length == 1 || y.length == 1 || x.startsWith(y) || y.startsWith(x))
          }
        }
      }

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

  enum AuthorAgreement derives CanEqual:
    case Same, FirstAuthor, Overlap, Disjoint, Unknown

  private enum Surname derives CanEqual:
    case Known, Guessed

  final private case class Person(surname: Vector[Text], givenNames: Vector[Text], certainty: Surname)

  type Similarity = Similarity.T
  object Similarity extends Newtype[Double, Pure]:
    def fixed(value: Similarity): PlanQuestions.Text =
      PlanQuestions.Text.read("%.2f".formatLocal(Locale.ROOT, unwrap(value)))

    private[exchange] def of(value: Double): Similarity = carry(value)

    private[exchange] def sketches(one: MinHash, other: MinHash): Similarity =
      if one.minima.isEmpty || one.minima.size != other.minima.size then carry(0d)
      else carry(one.minima.zip(other.minima).count((a, b) => a == b).toDouble / one.minima.size)
