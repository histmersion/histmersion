package com.histmersion
package web.kernel.request

import api.kernel.operation.{Input, Operation}

import java.nio.ByteBuffer

import scala.reflect.Typeable

object Encoding:
  def call[I, O](operation: Operation[I, O], input: I): Option[Call] =
    val written = operation.exchange.input.write(input)
    Option.when(written.headers.isEmpty && written.entity.forall(supported))(
      Call(operation.exchange.method, written.segments, written.parameters, written.body, written.entity)
    )

  private def supported(entity: Input.Entity): Boolean = entity match
    case Input.Entity.Binary(_)        => true
    case Input.Entity.Multipart(parts) =>
      parts.forall(part => summon[Typeable[ByteBuffer]].unapply(part.body).isDefined)
