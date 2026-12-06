package com.histmersion.util.ocr

import com.histmersion.util.http.Url
import com.histmersion.util.process.{Argument, Run}
import com.histmersion.util.storage.Root

final case class ConverterRuntime(home: Root, data: Root, port: Argument, url: Url, chunk: Run.Output, grace: Run.Grace)
