package com.histmersion.domain.kernel.capability

import scala.caps.SharedCapability

trait Io extends SharedCapability

trait Files extends Io
