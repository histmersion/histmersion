package com.histmersion
package util.data.exchange
import com.histmersion.util.problem.Problem

import java.io.InputStream

enum BlobSink:
  case Held(write: Array[Byte] => Unit)

  case Streamed(store: InputStream => Option[Problem])
