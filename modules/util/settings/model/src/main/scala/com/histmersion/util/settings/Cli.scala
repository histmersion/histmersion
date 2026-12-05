package com.histmersion.util.settings

import com.histmersion.kernel.{Newtype, Refusal}
import com.histmersion.util.storage.{Key, Root}
import io.github.iltotore.iron.constraint.any.Pure

final case class Cli(serverUrl: Cli.ServerUrl, tokenFile: Cli.TokenFile)

object Cli:
  type ServerUrl = ServerUrl.T
  object ServerUrl extends Newtype[String, Pure]

  final case class Located(directory: Root, name: Key)

  type TokenFile = TokenFile.T
  object TokenFile extends Newtype[String, Pure]:
    extension (file: TokenFile)
      def located: Option[Either[Refusal[Key], Located]] =
        val path = unwrap(file).trim
        Option.when(path.nonEmpty) {
          val cut = path.lastIndexOf('/')
          val directory = if cut < 0 then "." else if cut == 0 then "/" else path.substring(0, cut)
          Key.lift
            .parsed(carry(path.substring(cut + 1)))
            .map(name => Located(directory = Root.lift.carried(carry(directory)), name = name))
        }
