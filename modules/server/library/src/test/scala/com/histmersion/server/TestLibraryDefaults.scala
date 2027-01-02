package com.histmersion
package server

import domain.kernel.paging.Paging
import domain.kernel.problem.Problems
import domain.library.acquisition.{Acquiring, Attempt, Fetching}
import domain.library.ingest.{Converter, Ingest, Originals}
import domain.library.query.QueryService
import domain.library.search.Search
import domain.library.sources.{Body, Passages}
import util.nonempty.NonEmptyVector

trait TestLibraryDefaults extends TestMediaDefaults:
  def passages: Passages.Limits =
    Passages.Limits(
      shown = Passages.Count(10),
      maxShown = Passages.Count(50),
      context = Body.Length(600),
      maxContext = Body.Length(3000),
      maxMatches = Passages.Count(10000),
      time = Passages.Millis(2000L)
    )

  def searching: Search.Limits = Search.Limits(
    page = Paging.Size(20),
    most = Paging.Size(500),
    snippet = Search.SnippetChars(240),
    points = Search.Points(4000)
  )

  def query: QueryService = QueryService.InMemory(Vector.empty, Map.empty, clock)

  def noConverter: Converter = new Converter:
    def convert(original: Originals.Download, quality: Converter.Quality): Either[Problems, Converter.Document] =
      Left(NonEmptyVector.one(Converter.Problem.Refused))

  def noCopies: Fetching = new Fetching:
    def generation: Attempt.Generation = Attempt.Generation("offline")
    def fetch(wanted: Fetching.Wanted, path: Fetching.Path): Fetching.Fetched = Fetching.Fetched.Missing(Vector.empty)

  def legalOnly: Acquiring.Policy =
    Acquiring.Policy(unauthorised = Acquiring.Allowance.Withheld)

  def noItems: Ingest.Queue.Items = new Ingest.Queue.Items:
    def check(item: Ingest.Item): Either[Problems, Unit] =
      Left(NonEmptyVector.one(Ingest.Problem.MissingItem(item)))

object TestLibraryDefaults extends TestLibraryDefaults
