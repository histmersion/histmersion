package com.histmersion
package domain.library.acquisition

import domain.kernel.capability.Io
import kernel.Newtype

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure

import java.time.{Clock, Duration, Instant, LocalDate, OffsetDateTime, ZonedDateTime, ZoneOffset}
import java.time.format.DateTimeFormatter

import scala.util.Try

object CoreQuota:
  enum Admission derives CanEqual:
    case Allowed, Withheld

  trait Access extends Io:
    def search(): Admission
    def observe(reply: Reply): Unit

  type Count = Count.T
  object Count extends Newtype[Long, Pure]:
    private[CoreQuota] def carryParsed(count: Long): Count = carry(count)
    private[acquisition] def sum(one: Count, two: Count): Count = carry(unwrap(one) + unwrap(two))
    private[acquisition] def normal(count: Count): Count = carry(unwrap(count).max(0L))
    private[acquisition] def pace(count: Count): Count = carry(unwrap(count).max(1L))
    private[acquisition] def slot(recent: Vector[Time], cap: Count): Option[Time] =
      recent.reverseIterator.drop((unwrap(cap).min(Int.MaxValue.toLong) - 1L).toInt).nextOption()
    private[acquisition] def measured(before: Count, after: Count, reserved: Count, spent: Count): Count =
      carry((unwrap(spent) + unwrap(before) - unwrap(after) - unwrap(reserved)).max(0L))

  type Time = Time.T
  object Time extends Newtype[Instant, Pure]:
    def of(clock: Clock): Time = carry(clock.instant())
    def remaining(until: Time, clock: Clock): Duration = Duration.between(clock.instant(), unwrap(until))
    private[acquisition] def day(at: Time): LocalDate = unwrap(at).atZone(ZoneOffset.UTC).toLocalDate
    private[acquisition] def plus(at: Time, duration: Duration): Time = carry(unwrap(at).plus(duration))
    private[acquisition] def between(from: Time, to: Time): Duration = Duration.between(unwrap(from), unwrap(to))
    private[acquisition] def retry(text: HeaderValue, now: Time): Option[Time] =
      HeaderValue.retry(text, unwrap(now)).map(carry)
    private[acquisition] def midnight(at: Time): Time =
      carry(day(at).plusDays(1L).atStartOfDay(ZoneOffset.UTC).toInstant)

  type HeaderName = HeaderName.T
  object HeaderName extends Newtype[String, Pure]

  type HeaderValue = HeaderValue.T
  object HeaderValue extends Newtype[String, Pure]:
    def delay(duration: Duration): HeaderValue = carry(duration.toSeconds.toString)
    private[acquisition] def count(text: HeaderValue): Option[Count] =
      unwrap(text).trim.toLongOption.filter(_ >= 0L).map(Count.carryParsed)
    private[CoreQuota] def retry(text: HeaderValue, now: Instant): Option[Instant] =
      val written = unwrap(text).trim
      written.toLongOption
        .filter(_ >= 0L)
        .flatMap(seconds => Try(now.plusSeconds(seconds)).toOption)
        .orElse(
          Try(OffsetDateTime.parse(written, DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ssZ")).toInstant).toOption
        )
        .orElse(Try(OffsetDateTime.parse(written).toInstant).toOption)
        .orElse(Try(Instant.parse(written)).toOption)
        .orElse(Try(ZonedDateTime.parse(written, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant).toOption)

  type Reason = Reason.T
  object Reason extends Newtype[String, Pure]

  type Seconds = Seconds.T
  object Seconds extends Newtype[Long, Pure]:
    def rounded(duration: Duration): Seconds = carry((duration.toMillis.max(0L) + 999L) / 1000L)
    extension (seconds: Seconds) def duration: Duration = Duration.ofSeconds(unwrap(seconds))

  type Upstream = Upstream.T
  object Upstream extends Newtype[String, Pure]

  def upstream: Upstream = Upstream("core")

  enum Purpose derives CanEqual:
    case Lookup, Search, Download

  final case class Limits(
      perMinute: Count,
      dailyTokens: Count,
      searchDailyTokens: Count,
      lookupCost: Count,
      searchCost: Count,
      exhaustedPause: Duration,
      maxWait: Duration
  ):
    def cost(purpose: Purpose): Count = Count.normal(purpose match
      case Purpose.Lookup | Purpose.Download => lookupCost
      case Purpose.Search                    => searchCost)

  final case class Block(until: Time, why: Reason)
  final case class Window(limit: Option[Count], remaining: Option[Count], at: Time)
  final case class Download(before: Window, grant: Count)
  final case class State(
      day: LocalDate,
      lookupTokens: Count,
      searchTokens: Count,
      block: Option[Block],
      window: Option[Window],
      recent: Vector[Time],
      grants: Count,
      download: Option[Download]
  ):
    def stored: State =
      this.modify(_.recent).setTo(Vector.empty).modify(_.grants).setTo(Count(0L)).modify(_.download).setTo(None)

  object State:
    def fresh(now: Time): State = State(Time.day(now), Count(0L), Count(0L), None, None, Vector.empty, Count(0L), None)

  enum Reply:
    case Answered(headers: Map[HeaderName, HeaderValue])
    case Throttled(retry: Option[HeaderValue], headers: Map[HeaderName, HeaderValue] = Map.empty)
    case Failed

  enum Refusal derives CanEqual:
    case Blocked(until: Time)
    case Daily(until: Time)
    case SearchDaily(until: Time)
    case Paced(delay: Duration)

  final case class Reservation(state: State, delay: Duration)

  private def greater(one: Count, two: Count): Boolean = Ordering[Count].gt(one, two)
  private def after(one: Time, two: Time): Boolean = Ordering[Time].gt(one, two)

  def reserve(before: State, limits: Limits, purpose: Purpose, now: Time): Either[Refusal, Reservation] =
    val state = onDay(before, now)
    val cost = limits.cost(purpose)
    state.block.filter(block => after(one = block.until, two = now)) match
      case Some(block) => Left(Refusal.Blocked(block.until))
      case None
          if greater(
            one = Count.sum(one = Count.sum(one = state.lookupTokens, two = state.searchTokens), two = cost),
            two = limits.dailyTokens
          ) =>
        Left(Refusal.Daily(Time.midnight(now)))
      case None
          if purpose == Purpose.Search && greater(
            one = Count.sum(one = state.searchTokens, two = cost),
            two = limits.searchDailyTokens
          ) =>
        Left(Refusal.SearchDaily(Time.midnight(now)))
      case None =>
        val cap = Count.pace(
          state.window
            .flatMap(_.limit)
            .filter(limit => greater(one = limit, two = Count(0L)))
            .fold(limits.perMinute)(reported => Ordering[Count].min(reported, limits.perMinute))
        )
        val recent =
          state.recent.filter(taken => after(one = taken, two = Time.plus(now, Duration.ofMinutes(-1L)))).sorted
        val slot =
          Count.slot(recent, cap).fold(now)(taken => Ordering[Time].max(now, Time.plus(taken, Duration.ofMinutes(1L))))
        val wait = Time.between(from = now, to = slot)
        if wait.compareTo(limits.maxWait) > 0 then Left(Refusal.Paced(wait))
        else
          val spent = purpose match
            case Purpose.Lookup | Purpose.Download =>
              state.modify(_.lookupTokens).using(tokens => Count.sum(one = tokens, two = cost))
            case Purpose.Search => state.modify(_.searchTokens).using(tokens => Count.sum(one = tokens, two = cost))
          val grant = Count.sum(one = state.grants, two = Count(1L))
          val download = state.window
            .filter(window => recent.lastOption.forall(last => !after(one = last, two = window.at)))
            .filter(_ => purpose == Purpose.Download)
            .map(Download(_, grant))
          Right(
            Reservation(
              spent
                .modify(_.block)
                .setTo(None)
                .modify(_.recent)
                .setTo(recent :+ slot)
                .modify(_.grants)
                .setTo(grant)
                .modify(_.download)
                .setTo(download),
              wait
            )
          )

  def observed(before: State, limits: Limits, reply: Reply, now: Time): State =
    val state = onDay(before, now)
    val headers = reply match
      case Reply.Answered(headers)          => headers
      case Reply.Throttled(retry, reported) => retry.map(HeaderName("retry-after") -> _).toMap ++ reported
      case Reply.Failed                     => Map.empty[HeaderName, HeaderValue]
    val window = Window(
      limit = headers.get(HeaderName("x-ratelimit-limit")).flatMap(HeaderValue.count),
      remaining = headers.get(HeaderName("x-ratelimit-remaining")).flatMap(HeaderValue.count),
      at = now
    )
    val until = headers
      .get(HeaderName("x-ratelimit-retry-after"))
      .flatMap(Time.retry(_, now))
      .orElse(headers.get(HeaderName("retry-after")).flatMap(Time.retry(_, now)))
      .filter(retry => after(one = retry, two = now))
      .getOrElse(
        Time.plus(
          now,
          if limits.exhaustedPause.compareTo(Duration.ofSeconds(1L)) < 0 then Duration.ofSeconds(1L)
          else limits.exhaustedPause
        )
      )
    val reason = reply match
      case Reply.Throttled(_, _)                                     => Some(Reason("HTTP 429"))
      case Reply.Answered(_) if window.remaining.contains(Count(0L)) => Some(Reason("X-RateLimit-Remaining 0"))
      case Reply.Answered(_) | Reply.Failed                          => None
    val block = reason
      .map(why => Block(until, why))
      .fold(state.block)(next =>
        Some(state.block.filter(kept => after(one = kept.until, two = next.until)).getOrElse(next))
      )
    val measured = state.download
      .filter(_.grant == state.grants)
      .filter(download =>
        download.before.limit == window.limit && !after(
          one = window.at,
          two = Time.plus(download.before.at, Duration.ofMinutes(1L))
        )
      )
      .flatMap(download =>
        for
          was <- download.before.remaining
          is <- window.remaining if greater(one = was, two = is)
        yield Count
          .measured(before = was, after = is, reserved = limits.cost(Purpose.Download), spent = state.lookupTokens)
      )
    state
      .modify(_.block)
      .setTo(block)
      .modify(_.window)
      .setTo(if window.limit.isDefined || window.remaining.isDefined then Some(window) else state.window)
      .modify(_.download)
      .setTo(None)
      .modify(_.lookupTokens)
      .setTo(measured.getOrElse(state.lookupTokens))

  private def onDay(state: State, now: Time): State =
    if state.day.isEqual(Time.day(now)) then state
    else
      state
        .modify(_.day)
        .setTo(Time.day(now))
        .modify(_.lookupTokens)
        .setTo(Count(0L))
        .modify(_.searchTokens)
        .setTo(Count(0L))
        .modify(_.download)
        .setTo(None)
