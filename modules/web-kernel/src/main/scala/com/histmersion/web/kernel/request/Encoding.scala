package com.histmersion.web.kernel.request

import com.histmersion.api.kernel.operation.Operation

object Encoding:
  def call[I, O](operation: Operation[I, O], input: I): Option[Call] =
    val written = operation.exchange.input.write(input)
    Option.when(written.entity.isEmpty && written.headers.isEmpty)(
      Call(operation.exchange.method, written.segments, written.parameters, written.body)
    )
