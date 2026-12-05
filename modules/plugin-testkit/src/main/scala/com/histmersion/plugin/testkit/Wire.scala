package com.histmersion.plugin.testkit

import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.plugin.testkit.recorded.Exchange
import com.histmersion.util.http.{Address, Header, Http, Request, Response, Status, Url}
import com.histmersion.util.nonempty.NonEmptyVector
import com.histmersion.util.storage.Content
import java.util.concurrent.atomic.AtomicReference

final private[testkit] class Wire private (
    answer: Request => Either[Problems, Response],
    seen: AtomicReference[Vector[PluginHarness.Request]],
    trouble: AtomicReference[Vector[Problems]],
    network: Option[Wire.Network]
):
  def outbound: Http = network match
    case Some(reach) =>
      Http.scripted(
        request => sent(request),
        host => reach.resolve(host),
        (request, at, largest) =>
          val _ = seen.updateAndGet(_ :+ PluginHarness.Request(request.method, request.url))
          reach.download(request, at, largest)
      )
    case None => Http.scripted(request => sent(request))

  def requests: Vector[PluginHarness.Request] = seen.get()

  def problems: Option[Problems] =
    NonEmptyVector.from(trouble.get().flatMap(_.toVector))

  private def sent(request: Request): Either[Problems, Response] =
    val _ = seen.updateAndGet(_ :+ PluginHarness.Request(request.method, request.url))
    answer(request)

object Wire:
  final private case class Network(
      resolve: Url.Host => Either[Problems, Vector[Address]],
      download: (Request, Address, Response.Largest) => Either[Problems, Response]
  )

  def live(outbound: Http): Wire =
    Wire(outbound.send, fresh, fresh, Some(Network(outbound.addresses, outbound.download)))

  def recording(outbound: Http, recordings: Recordings): Wire =
    val trouble = fresh[Problems]
    val numbers = AtomicReference(Recordings.Number.first)
    def kept(request: Request, answer: Either[Problems, Response]): Either[Problems, Response] =
      val (exchange, body) = recorded(request, answer)
      val number = numbers.getAndUpdate(Recordings.Number.after)
      recordings.written(number, exchange, body).left.foreach(problems => trouble.updateAndGet(_ :+ problems))
      answer
    Wire(
      request => kept(request, outbound.send(request)),
      fresh,
      trouble,
      Some(
        Network(
          outbound.addresses,
          (request, at, largest) => kept(request, outbound.download(request, at, largest))
        )
      )
    )

  def replaying(entries: Vector[Recordings.Entry]): Wire =
    val trouble = fresh[Problems]
    val asked = AtomicReference(Map.empty[(Exchange.Verb, Url), Int])
    Wire(
      request =>
        val asking = Exchange.Verb.of(request.method) -> request.url
        val matching = entries.filter(entry => entry.exchange.verb -> entry.exchange.url == asking)
        if matching.isEmpty then
          val unrecorded = NonEmptyVector.one(TestkitProblem.Unrecorded(Vector(request.url)))
          val _ = trouble.updateAndGet(_ :+ unrecorded)
          Left(unrecorded)
        else
          val times = asked.getAndUpdate(seen => seen.updated(asking, seen.getOrElse(asking, 0) + 1))
          replayed(matching(times.getOrElse(asking, 0).min(matching.size - 1)))
      ,
      fresh,
      trouble,
      None
    )

  def stubbed(answers: Map[Url, Response]): Wire =
    Wire(request => Right(answers.getOrElse(request.url, notFound)), fresh, fresh, None)

  private def fresh[A]: AtomicReference[Vector[A]] = AtomicReference(Vector.empty[A])

  private def notFound: Response = Response(Status(404), Vector.empty, Content.of(IArray.empty[Byte]))

  private def kept: Vector[Header.Name] = Vector(
    Header.Name("content-type"),
    Header.Name("content-disposition"),
    Header.Name("location"),
    Header.Name("retry-after"),
    Header.Name("link"),
    Header.Name("last-modified"),
    Header.Name("etag"),
    Header.Name("x-ratelimit-limit"),
    Header.Name("x-ratelimit-remaining"),
    Header.Name("x-ratelimit-retry-after")
  )

  private def recorded(request: Request, answer: Either[Problems, Response]): (Exchange, Content) =
    answer match
      case Right(response) =>
        val headers = response.headers.collect {
          case Header(name, value) if kept.exists(_.sameAs(name) == Header.Match.Same) =>
            Exchange.Kept(name.lowered, value)
        }
        (Exchange(Exchange.Verb.of(request.method), request.url, Some(response.status), headers), response.body)
      case Left(_) =>
        (Exchange(Exchange.Verb.of(request.method), request.url, None, Vector.empty), Content.of(IArray.empty[Byte]))

  private def replayed(entry: Recordings.Entry): Either[Problems, Response] =
    entry.exchange.status match
      case Some(status) =>
        Right(Response(status, entry.exchange.headers.map(header => Header(header.name, header.value)), entry.body))
      case None => Left(NonEmptyVector.one(TestkitProblem.Unanswered(entry.exchange.url)))
