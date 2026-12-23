package com.histmersion
package api.library.agents

import sttp.tapir.{Schema, SchemaType}

private[agents] object Schemas:
  def omittableCollection[A](schema: Schema[?]): Schema[?] = schema.schemaType match
    case optional: SchemaType.SOption[?, ?] =>
      val collection = optional.element.as[Option[Vector[A]]].default(None)
      schema.description.fold(collection)(collection.description)
    case _ => schema
