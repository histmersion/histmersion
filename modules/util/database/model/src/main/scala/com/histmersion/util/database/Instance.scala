package com.histmersion.util.database

import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.Pure

object Instance:
  type Holder = Holder.T
  object Holder extends Newtype[String, Pure]:
    private[database] def written(text: String): Holder = carry(text)

  final case class Key(space: Key.Space, server: Key.Server)

  object Key:
    type Space = Space.T
    object Space extends Newtype[Int, Pure]:
      private[database] def number(space: Space): Int = unwrap(space)

    type Server = Server.T
    object Server extends Newtype[Int, Pure]:
      private[database] def number(server: Server): Int = unwrap(server)
