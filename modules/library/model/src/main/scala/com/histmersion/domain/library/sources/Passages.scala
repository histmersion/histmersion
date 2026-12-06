package com.histmersion.domain.library.sources

import com.histmersion.domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import com.histmersion.domain.library.Citekey
import com.histmersion.kernel.Newtype
import com.histmersion.util.nonempty.NonEmptyVector
import io.github.iltotore.iron.constraint.any.Pure
import java.time.Clock
import java.util.regex.{Pattern, PatternSyntaxException}
import scala.annotation.tailrec
import scala.collection.Searching.{Found, InsertionPoint}
import scala.util.control.ControlThrowable

final case class Passages(
    citekey: Citekey,
    query: Passages.Query,
    form: Passages.Form,
    matches: Passages.Count,
    counting: Passages.Counting,
    total: Passages.Count,
    shown: Vector[Passages.Passage],
    searched: Body.Length
)

object Passages:
  type Query = Query.T
  object Query extends Newtype[String, Pure]:
    private[sources] def of(raw: String): Query = carry(raw)

    extension (query: Query)
      private[sources] def trimmed: Option[Query] = Some(unwrap(query).trim).filter(_.nonEmpty).map(carry)
      private[sources] def plain: String = unwrap(query)

  enum Form derives CanEqual:
    case Literal, Pattern

  enum Counting derives CanEqual:
    case Complete, Stopped

  type Count = Count.T
  object Count extends Newtype[Int, Pure]:
    private[sources] def of(number: Int): Count = carry(number)
    extension (count: Count) private[sources] def number: Int = unwrap(count)

  type Millis = Millis.T
  object Millis extends Newtype[Long, Pure]:
    extension (millis: Millis) private[sources] def span: Long = unwrap(millis)

  type Reason = Reason.T
  object Reason extends Newtype[String, Pure]:
    private[sources] def reported(refused: PatternSyntaxException): Reason = carry(refused.getDescription)

  final case class Passage(from: Body.Offset, heading: Option[Body.Heading], text: Body.Text, spans: Vector[Span])

  final case class Span(start: Body.Offset, end: Body.Offset)

  final case class Asked(query: Query, form: Form, shown: Option[Count], context: Option[Body.Length])

  final case class Limits(
      shown: Count,
      maxShown: Count,
      context: Body.Length,
      maxContext: Body.Length,
      maxMatches: Count,
      time: Millis
  ):
    private[sources] def shownOf(asked: Option[Count]): Int =
      asked.map(_.number).filter(_ > 0).getOrElse(shown.number).max(1).min(maxShown.number.max(1))

    private[sources] def contextOf(asked: Option[Body.Length]): Int =
      asked.map(_.units).filter(_ >= 0).getOrElse(context.units).max(0).min(maxContext.units.max(0))

  enum Problem extends KernelProblem derives CanEqual:
    case Unasked
    case Malformed(query: Query, at: Option[Count], reason: Reason)
    case Slow(query: Query, time: Millis)

    def outcome: Outcome = Outcome.Usage

  private[sources] def found(
      citekey: Citekey,
      body: Body,
      asked: Asked,
      limits: Limits,
      clock: Clock
  ): Either[Problems, Passages] =
    asked.query.trimmed
      .toRight(NonEmptyVector.one[KernelProblem](Problem.Unasked))
      .flatMap(query =>
        compiled(query, asked.form).flatMap { pattern =>
          val text = body.text.plain
          val folded = Folded.of(text)
          val until = clock.millis() + limits.time.span.max(1L)
          scanned(pattern, folded, text, limits.maxMatches.number.max(1), clock, until)
            .toRight(NonEmptyVector.one[KernelProblem](Problem.Slow(query, limits.time)))
            .map { (hits, counting) =>
              val ranges = merged(hits, text, limits.contextOf(asked.context))
              val headings = Headings(body, text)
              Passages(
                citekey = citekey,
                query = query,
                form = asked.form,
                matches = Count.of(hits.size),
                counting = counting,
                total = Count.of(ranges.size),
                shown = ranges.take(limits.shownOf(asked.shown)).map(_.passage(text, headings)),
                searched = body.text.length
              )
            }
        }
      )

  private def compiled(query: Query, form: Form): Either[Problems, Pattern] =
    val flags = Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE | Pattern.MULTILINE
    form match
      case Form.Pattern =>
        try Right(Pattern.compile(Folded.of(query.plain).text, flags))
        catch
          case refused: PatternSyntaxException =>
            Left(
              NonEmptyVector.one(
                Problem.Malformed(
                  query = query,
                  at = Option.when(refused.getIndex >= 0)(Count.of(refused.getIndex)),
                  reason = Reason.reported(refused)
                )
              )
            )
      case Form.Literal =>
        val words = Folded.of(query.plain).text.split("\\s+").toVector.filter(_.nonEmpty)
        Right(Pattern.compile(words.map(word => Pattern.quote(word)).mkString("\\s+"), flags))

  final private class TimedOut extends ControlThrowable

  final private[sources] case class Hit(private[sources] val start: Int, private[sources] val end: Int)

  private def scanned(
      pattern: Pattern,
      folded: Folded,
      source: String,
      most: Int,
      clock: Clock,
      until: Long
  ): Option[(Vector[Hit], Counting)] =
    var reads = 0
    final class Bounded(underlying: CharSequence) extends CharSequence:
      override def length(): Int = underlying.length
      override def charAt(index: Int): Char =
        reads += 1
        if (reads & 1023) == 0 && clock.millis() > until then throw TimedOut()
        underlying.charAt(index)
      override def subSequence(start: Int, end: Int): CharSequence =
        Bounded(underlying.subSequence(start, end))
      override def toString: String = underlying.toString

    val matcher = pattern.matcher(Bounded(folded.text))

    @tailrec
    def loop(count: Int, hits: List[Hit]): (Vector[Hit], Counting) =
      if !matcher.find() then (hits.reverse.toVector, Counting.Complete)
      else if clock.millis() > until then throw TimedOut()
      else if matcher.end() <= matcher.start() then loop(count, hits)
      else if count == most then (hits.reverse.toVector, Counting.Stopped)
      else
        val hit = Hit(start = folded.start(matcher.start()), end = folded.end(index = matcher.end(), source = source))
        loop(count + 1, hit :: hits)

    try Some(loop(0, Nil))
    catch case _: TimedOut => None

  final private[sources] case class Range(
      private[sources] val start: Int,
      private[sources] val end: Int,
      private[sources] val first: Int,
      private[sources] val hits: List[Hit]
  ):
    private[sources] def passage(text: String, headings: Headings): Passage =
      Passage(
        from = Body.Offset.at(start),
        heading = headings.at(first),
        text = Body.Text.of(text.substring(start, end)),
        spans = hits.reverse.toVector.map(hit =>
          Span(start = Body.Offset.at(hit.start - start), end = Body.Offset.at(hit.end - start))
        )
      )

  private def merged(hits: Vector[Hit], text: String, context: Int): Vector[Range] =
    val half = context / 2

    @tailrec
    def loop(rest: List[Hit], closed: List[Range], open: Option[Range]): Vector[Range] =
      rest match
        case Nil          => (open.toList ++ closed).reverse.toVector
        case hit :: later =>
          open match
            case Some(range) if hit.start < range.end =>
              val grown = Range(
                start = range.start,
                end = range.end.max(hit.end),
                first = range.first,
                hits = hit :: range.hits
              )
              loop(later, closed, Some(grown))
            case _ =>
              val floor = open.fold(0)(_.end)
              val begun = Range(
                start =
                  skipBlanks(text, from = startOf(text, at = hit.start, half = half).max(floor), upTo = hit.start),
                end = endOf(text, at = hit.end, half = half),
                first = hit.start,
                hits = List(hit)
              )
              loop(later, open.toList ++ closed, Some(begun))

    loop(hits.toList, Nil, None)

  private[sources] def startOf(text: String, at: Int, half: Int): Int =
    val low = (at - half).max(0)
    val begin =
      if low == 0 then 0
      else
        val lineBreak = text.indexOf('\n', low - 1)
        if lineBreak >= 0 && lineBreak + 1 <= at then lineBreak + 1
        else
          val space = text.indexWhere(_.isWhitespace, low - 1)
          if space >= 0 && space + 1 <= at then space + 1 else low
    skipBlanks(text, from = begin, upTo = at)

  @tailrec
  private def skipBlanks(text: String, from: Int, upTo: Int): Int =
    if from < upTo && text.charAt(from).isWhitespace then skipBlanks(text, from = from + 1, upTo = upTo) else from

  private[sources] def endOf(text: String, at: Int, half: Int): Int =
    val high = (at + half).min(text.length)
    val finish =
      if high == text.length then high
      else
        val lineBreak = text.lastIndexOf('\n', high)
        if lineBreak >= at then lineBreak
        else
          val space = text.lastIndexWhere(_.isWhitespace, high)
          if space >= at then space else high
    dropBlanks(text, to = finish, downTo = at)

  @tailrec
  private def dropBlanks(text: String, to: Int, downTo: Int): Int =
    if to > downTo && text.charAt(to - 1).isWhitespace then dropBlanks(text, to = to - 1, downTo = downTo) else to

  final private[sources] class Headings(body: Body, text: String):
    private val starts: Vector[Int] =
      body.chunks
        .scanLeft(0)((at, chunk) => at + chunk.text.plain.length + Body.Text.separator.length)
        .take(body.chunks.size)

    private lazy val written: Vector[(Int, Body.Heading)] =
      """(?m)^#{1,6}[ \t]+(.*?)[ \t]*#*[ \t]*$""".r
        .findAllMatchIn(text)
        .flatMap(found =>
          found.group(1) match
            case heading: String if heading.nonEmpty => Some((found.start, Body.Heading.of(heading)))
            case _                                   => None
        )
        .toVector

    private[sources] def at(offset: Int): Option[Body.Heading] =
      val chunk = starts.search(offset) match
        case Found(index)          => index
        case InsertionPoint(index) => index - 1
      body.chunks
        .lift(chunk)
        .flatMap(_.heading)
        .orElse(written.takeWhile(_._1 <= offset).lastOption.map(_._2))

  final private[sources] class Folded(private[sources] val text: String, back: Array[Int]):
    private[sources] def start(index: Int): Int = back(index)

    private[sources] def end(index: Int, source: String): Int =
      if index <= 0 then 0
      else
        source.indexWhere(character => !mark(character), back(index - 1) + 1) match
          case -1    => source.length
          case after => after

  private[sources] object Folded:
    private[sources] def of(source: String): Folded =
      var size = 0
      var index = 0
      while index < source.length do
        size += foldedLength(source.charAt(index))
        index += 1
      val characters = new Array[Char](size)
      val back = new Array[Int](size + 1)
      var at = 0
      index = 0
      while index < source.length do
        val character = source.charAt(index)
        if character < '\u0080' then
          characters(at) = character
          back(at) = index
          at += 1
        else
          val piece = folding(character)
          var within = 0
          while within < piece.length do
            characters(at) = piece.charAt(within)
            back(at) = index
            at += 1
            within += 1
        index += 1
      back(size) = source.length
      new Folded(String(characters), back)

  private def foldedLength(character: Char): Int =
    if character < '\u0080' then 1 else folding(character).length

  private def folding(character: Char): String =
    if character < '\u0080' then character.toString
    else
      character match
        case '\u2018' | '\u2019' | '\u201a' | '\u201b' | '\u2032'                       => "'"
        case '\u201c' | '\u201d' | '\u201e' | '\u201f' | '\u2033'                       => "\""
        case '\u2010' | '\u2011' | '\u2012' | '\u2013' | '\u2014' | '\u2015' | '\u2212' => "-"
        case '\u00a0' | '\u2007' | '\u2009' | '\u202f'                                  => " "
        case '\u00ad'                                                                   => ""
        case '\ufb00'                                                                   => "ff"
        case '\ufb01'                                                                   => "fi"
        case '\ufb02'                                                                   => "fl"
        case '\ufb03'                                                                   => "ffi"
        case '\ufb04'                                                                   => "ffl"
        case _                                                                          => latin(character)

  private def mark(character: Char): Boolean = character >= '\u0300' && character <= '\u036f'

  private def latin(character: Char): String =
    if mark(character) then ""
    else
      ligature(character).getOrElse {
        val at = letters.indexOf(character.toInt)
        if at >= 0 && at % 2 == 0 then letters.charAt(at + 1).toString else character.toString
      }

  private def ligature(character: Char): Option[String] = character match
    case '\u02bf' | '\u02be' => Some("")
    case 'Æ' | 'Ǣ' | 'Ǽ'     => Some("AE")
    case 'æ' | 'ǣ' | 'ǽ'     => Some("ae")
    case 'Þ'                 => Some("TH")
    case 'þ'                 => Some("th")
    case 'ß'                 => Some("ss")
    case 'ẞ'                 => Some("SS")
    case 'Ĳ'                 => Some("IJ")
    case 'ĳ'                 => Some("ij")
    case 'Œ'                 => Some("OE")
    case 'œ'                 => Some("oe")
    case 'Ǆ' | 'Ǳ'           => Some("DZ")
    case 'ǅ' | 'ǲ'           => Some("Dz")
    case 'ǆ' | 'ǳ'           => Some("dz")
    case 'Ǉ'                 => Some("LJ")
    case 'ǈ'                 => Some("Lj")
    case 'ǉ'                 => Some("lj")
    case 'Ǌ'                 => Some("NJ")
    case 'ǋ'                 => Some("Nj")
    case 'ǌ'                 => Some("nj")
    case 'Ỻ'                 => Some("LL")
    case 'ỻ'                 => Some("ll")
    case _                   => None

  private def letters: String =
    "ÀAÁAÂAÃAÄAÅAÇCÈEÉEÊEËEÌIÍIÎIÏIÐDÑNÒOÓOÔOÕOÖOØOÙUÚUÛUÜUÝYàaáaâaãaäaåaçcèeéeêeëeìi" +
      "íiîiïiðdñnòoóoôoõoöoøoùuúuûuüuýyÿy" +
      "ĀAāaĂAăaĄAąaĆCćcĈCĉcĊCċcČCčcĎDďdĐDđdĒEēeĔEĕeĖEėeĘEęeĚEěeĜGĝgĞGğgĠGġgĢGģgĤHĥhĦHħh" +
      "ĨIĩiĪIīiĬIĭiĮIįiİIıiĴJĵjĶKķkĸqĹLĺlĻLļlĽLľlĿLŀlŁLłlŃNńnŅNņnŇNňnŉnŊNŋnŌOōoŎOŏoŐOőo" +
      "ŔRŕrŖRŗrŘRřrŚSśsŜSŝsŞSşsŠSšsŢTţtŤTťtŦTŧtŨUũuŪUūuŬUŭuŮUůuŰUűuŲUųuŴWŵwŶYŷyŸYŹZźzŻZ" +
      "żzŽZžzſs" +
      "ƀbƁBƇCƈcƉDƊDƑFƒfƗIƘKƙkƚlƝNƞnƟOƠOơoƤPƥpƫtƬTƭtƮTƯUưuƲVƳYƴyƵZƶzǍAǎaǏIǐiǑOǒoǓUǔuǕUǖu" +
      "ǗUǘuǙUǚuǛUǜuǝeǞAǟaǠAǡaǤGǥgǦGǧgǨKǩkǪOǫoǬOǭoǰjǴGǵgǸNǹnǺAǻaǾOǿoȀAȁaȂAȃaȄEȅeȆEȇeȈIȉi" +
      "ȊIȋiȌOȍoȎOȏoȐRȑrȒRȓrȔUȕuȖUȗuȘSșsȚTțtȞHȟhȡdȤZȥzȦAȧaȨEȩeȪOȫoȬOȭoȮOȯoȰOȱoȲYȳyȴlȵnȶt" +
      "ȷjȺAȻCȼcȽLȾTȿsɀzɃBɄUɆEɇeɈJɉjɌRɍrɎYɏy" +
      "ḀAḁaḂBḃbḄBḅbḆBḇbḈCḉcḊDḋdḌDḍdḎDḏdḐDḑdḒDḓdḔEḕeḖEḗeḘEḙeḚEḛeḜEḝeḞFḟfḠGḡgḢHḣhḤHḥhḦHḧh" +
      "ḨHḩhḪHḫhḬIḭiḮIḯiḰKḱkḲKḳkḴKḵkḶLḷlḸLḹlḺLḻlḼLḽlḾMḿmṀMṁmṂMṃmṄNṅnṆNṇnṈNṉnṊNṋnṌOṍoṎOṏo" +
      "ṐOṑoṒOṓoṔPṕpṖPṗpṘRṙrṚRṛrṜRṝrṞRṟrṠSṡsṢSṣsṤSṥsṦSṧsṨSṩsṪTṫtṬTṭtṮTṯtṰTṱtṲUṳuṴUṵuṶUṷu" +
      "ṸUṹuṺUṻuṼVṽvṾVṿvẀWẁwẂWẃwẄWẅwẆWẇwẈWẉwẊXẋxẌXẍxẎYẏyẐZẑzẒZẓzẔZẕzẖhẗtẘwẙyẜsẝsẠAạaẢAảa" +
      "ẤAấaẦAầaẨAẩaẪAẫaẬAậaẮAắaẰAằaẲAẳaẴAẵaẶAặaẸEẹeẺEẻeẼEẽeẾEếeỀEềeỂEểeỄEễeỆEệeỈIỉiỊIịi" +
      "ỌOọoỎOỏoỐOốoỒOồoỔOổoỖOỗoỘOộoỚOớoỜOờoỞOởoỠOỡoỢOợoỤUụuỦUủuỨUứuỪUừuỬUửuỮUữuỰUựuỲYỳy" +
      "ỴYỵyỶYỷyỸYỹy"
