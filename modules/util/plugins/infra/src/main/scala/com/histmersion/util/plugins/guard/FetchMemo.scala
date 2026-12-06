package com.histmersion.util.plugins.guard

import com.histmersion.plugin.api.{Http, Plugin, SourceFetcher}
import com.histmersion.util.runtime.Serial
import java.util.concurrent.atomic.AtomicReference

final class FetchMemo extends SourceFetcher.Memo:
  private val replies = AtomicReference(Map.empty[Http.Url, Either[Plugin.Failure, Http.Answer]])
  private val serial = Serial()

  def apply(url: Http.Url)(load: => Either[Plugin.Failure, Http.Answer]): Either[Plugin.Failure, Http.Answer] =
    serial {
      replies.get().get(url) match
        case Some(answer) => answer
        case None         =>
          val answer = load
          replies.set(replies.get().updated(url, answer))
          answer
    }
