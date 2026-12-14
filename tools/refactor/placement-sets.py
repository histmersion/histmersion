import argparse
import pathlib
import re
import unittest


def transform(source):
    source = re.sub(r'(PlaceService\.InMemory\((?:state|catalogue))(?=[,)])(?!, (?:new domain\.catalogue\.events\.GeometryCodec|GeometryCodec\())',
                    r'\1, new domain.catalogue.events.GeometryCodec, '
                    r'domain.catalogue.gazetteer.GazetteerService.ToleranceKm(10.0)', source)
    if 'new domain.catalogue.events.GeometryCodec' in source:
        imports = '\n'.join(re.findall(r'(?m)^import [^\n]+(?:\n[ \t]+[^\n]+)*', source))
        added = ''.join('import ' + package + '.' + name + '\n' for package, name in
                        (('domain.catalogue.events', 'GeometryCodec'),
                         ('domain.catalogue.gazetteer', 'GazetteerService'))
                        if not re.search(r'\b' + name + r'\b', imports))
        if added and source.startswith('package '):
            source = source.replace('\n\nimport ', '\n\n' + added + 'import ', 1)
        source = source.replace('new domain.catalogue.events.GeometryCodec', 'GeometryCodec()')
        source = source.replace('domain.catalogue.gazetteer.GazetteerService.ToleranceKm', 'GazetteerService.ToleranceKm')
    source = source.replace('placements: Map[String, Place.Id] = Map.empty',
                            'placements: Set[(String, Place.Id)] = Set.empty')
    source = re.sub(r'(placements\s*=\s*)Map(?=\(|\.empty)', r'\1Set', source)
    source = source.replace('.placements.filter((_, placed) => placed == id).keys.toVector',
                            '.placements.iterator.filter((_, placed) => placed == id).map(_._1).toVector.sorted')
    source = source.replace('.placements.valuesIterator', '.placements.iterator.map(_._2)')
    source = source.replace('state.placements.keys.size', 'state.placements.map(_._1).size')
    source = source.replace('current.placements.contains(finding)',
                            'current.placements.exists((id, _) => id == finding)')
    source = source.replace('kept.placements.get(Event.FindingRef.Id.rawOf(f.id)).contains(p.id)',
                            'kept.placements.contains(Event.FindingRef.Id.rawOf(f.id) -> p.id)')
    return source


class Fixtures(unittest.TestCase):
    def test_seed(self):
        self.assertEqual(transform('placements = Map("f" -> hill), places = Map(hill -> place)'),
                         'placements = Set("f" -> hill), places = Map(hill -> place)')

    def test_constructor(self):
        expected = 'PlaceService.InMemory(state, GeometryCodec(), GazetteerService.ToleranceKm(10.0), referrers)'
        self.assertEqual(transform('PlaceService.InMemory(state, referrers)'), expected)
        self.assertEqual(transform(expected), expected)

    def test_field(self):
        self.assertEqual(transform('placements: Map[String, Place.Id] = Map.empty'),
                         'placements: Set[(String, Place.Id)] = Set.empty')

    def test_multiple_locations(self):
        self.assertEqual(transform('current.placements.contains(finding)'),
                         'current.placements.exists((id, _) => id == finding)')
        self.assertEqual(transform('state.placements.keys.size'), 'state.placements.map(_._1).size')

    def test_iteration(self):
        self.assertEqual(transform('snapshot.placements.valuesIterator.contains(place.id)'),
                         'snapshot.placements.iterator.map(_._2).contains(place.id)')
        self.assertEqual(transform('current.placements.filter((_, placed) => placed == id).keys.toVector'),
                         'current.placements.iterator.filter((_, placed) => placed == id).map(_._1).toVector.sorted')

    def test_lookup(self):
        self.assertEqual(transform('kept.placements.get(Event.FindingRef.Id.rawOf(f.id)).contains(p.id)'),
                         'kept.placements.contains(Event.FindingRef.Id.rawOf(f.id) -> p.id)')

    def test_idempotent(self):
        source = 'placements = Map("f" -> hill)'
        self.assertEqual(transform(transform(source)), transform(source))


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--apply', action='store_true')
    parser.add_argument('--test', action='store_true')
    args = parser.parse_args()
    if args.test:
        result = unittest.TextTestRunner().run(unittest.defaultTestLoader.loadTestsFromTestCase(Fixtures))
        return int(not result.wasSuccessful())
    root = pathlib.Path(__file__).resolve().parents[2]
    for area in ('modules/catalogue', 'modules/server/src/test'):
        for path in sorted((root / area).rglob('*.scala')):
            source = path.read_text()
            written = transform(source)
            if source != written:
                print(path.relative_to(root))
                if args.apply:
                    path.write_text(written)
    return 0


if __name__ == '__main__':
    raise SystemExit(main())
