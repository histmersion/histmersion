package com.histmersion.domain.kernel.capability

import scala.caps.{Classifier, SharedCapability}

trait Tx extends SharedCapability, Classifier
