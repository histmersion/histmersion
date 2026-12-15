package com.histmersion
package util.plugins.guard

import domain.kernel.problem.Problem
import plugin.api.{Http, Log, Plugin, SourceFetcher}
import util.http.{Address, Http as Outbound, HttpProblem, Request, Response, Status, Url}
import util.plugins.CopyLimit

import java.security.{MessageDigest, NoSuchAlgorithmException}
import java.util.HexFormat

import scala.annotation.tailrec

final class HostDownload(outbound: Outbound, largest: CopyLimit) extends SourceFetcher.Pages:
  def read(url: Http.Url): Either[Plugin.Failure, SourceFetcher.Page] =
    followed(Url.lift.rewrapped(url), 0).left
      .map {
        case HostDownload.Stop.Oversized       => Plugin.Failure.Broken(Plugin.Failure.Breakage.Garbled)
        case HostDownload.Stop.Failed(failure) => failure
      }
      .flatMap { (resolved, response) =>
        GrantedHttp.judged(response).map(answer => SourceFetcher.Page(Http.Url.lift.rewrapped(resolved), answer))
      }

  def settled(fetched: SourceFetcher.Fetched^, log: Log^): SourceFetcher.Fetched = fetched match
    case SourceFetcher.Fetched.Elsewhere(copies)         => fetch(copies, log)
    case SourceFetcher.Fetched.Found(file)               => SourceFetcher.Fetched.Found(file)
    case SourceFetcher.Fetched.Miss(absence, failure)    => SourceFetcher.Fetched.Miss(absence, failure)
    case SourceFetcher.Fetched.Refused(refusal, failure) => SourceFetcher.Fetched.Refused(refusal, failure)
    case SourceFetcher.Fetched.AfterCopies(_, _)         => Guarded.nestedFallback

  def fetch(copies: Vector[SourceFetcher.Copy], log: Log^): SourceFetcher.Fetched =
    @tailrec def next(rest: List[SourceFetcher.Copy], last: SourceFetcher.Fetched): SourceFetcher.Fetched =
      rest match
        case Nil           => last
        case copy :: later =>
          one(copy, log) match
            case found @ SourceFetcher.Fetched.Found(_) => found
            case missed @ (SourceFetcher.Fetched.Miss(_, _) | SourceFetcher.Fetched.Refused(_, _) |
                SourceFetcher.Fetched.Elsewhere(_) | SourceFetcher.Fetched.AfterCopies(_, _)) =>
              next(later, missed)
    next(copies.toList, SourceFetcher.Fetched.Miss(SourceFetcher.Absence.NotHeld, Plugin.Failure.NotFound))

  private def one(copy: SourceFetcher.Copy, log: Log^): SourceFetcher.Fetched =
    followed(Url.lift.rewrapped(copy.url), 0) match
      case Left(HostDownload.Stop.Oversized) =>
        log.info(Log.Line.of(s"${copy.url.plain} is larger than acquire.download.max-bytes: no copy"))
        HostDownload.garbled
      case Left(HostDownload.Stop.Failed(failure)) =>
        log.info(Log.Line.of(s"the host could not download ${copy.url.plain}: no copy"))
        HostDownload.answer(failure)
      case Right((_, response)) =>
        val bytes = response.body.toBytes
        if copy.extension.plain.equalsIgnoreCase("pdf") && !Guarded.pdf(bytes) then
          log.info(Log.Line.of(s"${copy.url.plain} is named a PDF and is none: no copy"))
          HostDownload.garbled
        else if !copy.md5.forall(expected =>
            HostDownload.md5(bytes).contains(expected.plain.toLowerCase(java.util.Locale.ROOT))
          )
        then
          log.info(Log.Line.of(s"${copy.url.plain} does not match its record's MD5: no copy"))
          HostDownload.garbled
        else
          SourceFetcher.Fetched.Found(
            SourceFetcher.File(
              copy.source,
              Some(copy.url),
              SourceFetcher.File.Bytes.of(bytes),
              copy.extension,
              copy.licence
            )
          )

  @tailrec private def followed(url: Url, hops: Int): Either[HostDownload.Stop, (Url, Response)] =
    admitted(url) match
      case Left(refused) => Left(HostDownload.Stop.Failed(refused))
      case Right(at)     =>
        outbound.download(Request.get(url), at, Response.Largest.lift.rewrapped(largest)) match
          case Left(problems) if problems.exists(oversized) => Left(HostDownload.Stop.Oversized)
          case Left(_)       => Left(HostDownload.Stop.Failed(Plugin.Failure.Unreachable))
          case Right(answer) =>
            answer.redirect(url) match
              case Some(_) if hops >= GrantedHttp.hopLimit =>
                Left(HostDownload.Stop.Failed(Plugin.Failure.Unreachable))
              case Some(location) => followed(location, hops + 1)
              case None           =>
                if answer.status.family == Status.Family.Success then Right((url, answer))
                else Left(HostDownload.Stop.Failed(GrantedHttp.failure(answer)))

  private def oversized(problem: Problem): Boolean = problem match
    case HttpProblem.Oversized(_) => true
    case _                        => false

  private def admitted(url: Url): Either[Plugin.Failure, Address] =
    (url.transport, url.host) match
      case (Some(Url.Transport.Https), Some(host)) =>
        outbound.addresses(host) match
          case Left(_)                                                    => Left(Plugin.Failure.Unreachable)
          case Right(first +: others) if (first +: others).forall(public) => Right(first)
          case Right(_)                                                   => Left(HostDownload.outsidePolicy)
      case (Some(Url.Transport.Https), None) | (Some(Url.Transport.Http), _) | (None, _) =>
        Left(HostDownload.outsidePolicy)

  private def public(address: Address): Boolean = address.reach == Address.Reach.Public

object HostDownload:
  private def md5(bytes: IArray[Byte]): Option[String] =
    try
      val digest = MessageDigest.getInstance("MD5")
      bytes.iterator.foreach(digest.update)
      Some(HexFormat.of().formatHex(digest.digest()))
    catch case _: NoSuchAlgorithmException => None

  private enum Stop:
    case Oversized
    case Failed(failure: Plugin.Failure)

  private def outsidePolicy: Plugin.Failure = Plugin.Failure.Broken(Plugin.Failure.Breakage.Ungranted)

  private def garbled: SourceFetcher.Fetched =
    SourceFetcher.Fetched.Miss(SourceFetcher.Absence.NotHeld, Plugin.Failure.Broken(Plugin.Failure.Breakage.Garbled))

  private def answer(failure: Plugin.Failure): SourceFetcher.Fetched = failure match
    case Plugin.Failure.NotFound          => SourceFetcher.Fetched.Miss(SourceFetcher.Absence.NotHeld, failure)
    case Plugin.Failure.RateLimited(_, _) => SourceFetcher.Fetched.Miss(SourceFetcher.Absence.RateLimited, failure)
    case Plugin.Failure.Unreachable       => SourceFetcher.Fetched.Miss(SourceFetcher.Absence.Unanswered, failure)
    case Plugin.Failure.Refused(_)        => SourceFetcher.Fetched.Refused(SourceFetcher.Refusal.BotChallenge, failure)
    case Plugin.Failure.Invalid(_)        => SourceFetcher.Fetched.Miss(SourceFetcher.Absence.Unconfigured, failure)
    case Plugin.Failure.Broken(_)         => SourceFetcher.Fetched.Miss(SourceFetcher.Absence.NotHeld, failure)
    case Plugin.Failure.Unreadable(_)     => SourceFetcher.Fetched.Miss(SourceFetcher.Absence.NotHeld, failure)
