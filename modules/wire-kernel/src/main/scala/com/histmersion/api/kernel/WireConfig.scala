package com.histmersion
package api.kernel

import hearth.kindlings.jsoniterderivation.JsoniterConfig

object WireConfig:
  given json: JsoniterConfig =
    JsoniterConfig.default.withCirceLikeObjectEncoding.withEnumAsStrings.withRequireCollectionFields.withEmptyCollectionsAsEmpty
      .withSkipUnexpectedFields(true)

  object Strict:
    given json: JsoniterConfig =
      JsoniterConfig.default.withCirceLikeObjectEncoding.withEnumAsStrings.withRequireCollectionFields.withEmptyCollectionsAsEmpty
        .withSkipUnexpectedFields(false)
        .withSkipNestedOptionValues
        .withTransientNone
