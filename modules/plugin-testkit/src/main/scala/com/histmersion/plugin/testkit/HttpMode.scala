package com.histmersion.plugin.testkit

import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.util.http.{Client, Response, Url}
import com.histmersion.util.nonempty.NonEmptyVector
import com.histmersion.util.storage.Root
import java.util.Locale

/** Where a harness's requests go. Whatever the mode, a plugin's request passes the host's grants and credential headers
  * first, exactly as on the server; only the wire differs.
  */
enum HttpMode:
  /** The real network through util.http's client, nothing kept. */
  case Live(client: Client)

  /** The real network, and every exchange written to `directory`, replacing what an earlier recording left there: per
    * exchange a `NNN.json` (method, URL, status and the answer's `content-type`, `content-disposition`, `location`,
    * `retry-after`, `link`, `last-modified` and `etag` headers) and its body as `NNN.body`. A request's own headers are
    * never written, so neither is a credential the host adds to them.
    */
  case Record(directory: Root, client: Client)

  /** No network: each request is answered from what [[Record]] wrote, in the order it was recorded; a request asked
    * more often than recorded gets its last answer again. A request with no recording reaches the plugin as an
    * unreachable upstream, and the harness's run then answers [[TestkitProblem.Unrecorded]] naming the URLs.
    */
  case Replay(directory: Root)

  /** No network: canned answers by exact URL; any other URL answers 404. */
  case Stub(answers: Map[Url, Response])

object HttpMode:
  /** Every request answers 404: a test that must not touch the network. */
  def offline: HttpMode = Stub(Map.empty)

  /** The mode of a test of one recorded case, from the environment the caller passes (the test's own `sys.env`):
    *   - `HISTMERSION_PLUGIN_HTTP` = `live`, `record` or `replay` decides when set (any other value is
    *     [[TestkitProblem.UnknownMode]]);
    *   - otherwise [[Replay]] when `directory` holds a recording, offline, in CI too;
    *   - otherwise [[Live]] when `HISTMERSION_PLUGIN_LIVE` is `1`, `true` or `yes`;
    *   - otherwise [[TestkitProblem.NothingRecorded]], the reason to skip the test.
    */
  def chosen(directory: Root, client: Client, environment: Map[String, String]): Either[Problems, HttpMode] =
    environment.get("HISTMERSION_PLUGIN_HTTP").map(_.trim.toLowerCase(Locale.ROOT)).filter(_.nonEmpty) match
      case Some("live")   => Right(Live(client))
      case Some("record") => Right(Record(directory, client))
      case Some("replay") => Right(Replay(directory))
      case Some(_)        => Left(NonEmptyVector.one(TestkitProblem.UnknownMode))
      case None           =>
        if Recordings.held(directory) then Right(Replay(directory))
        else if environment.get("HISTMERSION_PLUGIN_LIVE").map(_.trim.toLowerCase(Locale.ROOT)).exists(asked)
        then Right(Live(client))
        else Left(NonEmptyVector.one(TestkitProblem.NothingRecorded(directory)))

  private def asked(value: String): Boolean = value == "1" || value == "true" || value == "yes"
