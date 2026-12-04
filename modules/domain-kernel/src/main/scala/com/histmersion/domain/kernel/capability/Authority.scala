package com.histmersion.domain.kernel.capability

import scala.caps.{Classifier, SharedCapability}

trait Authority extends SharedCapability, Classifier
