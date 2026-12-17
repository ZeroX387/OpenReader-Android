# Binary regression fixtures

- `SampleDoc.doc` is the small legacy Word binary sample named `SampleDoc.doc` from the Apache POI project test data (`test-data/document/SampleDoc.doc`). It is used only as an import regression fixture. Upstream project: https://github.com/apache/poi. The Apache POI project is distributed under the Apache License 2.0; see https://www.apache.org/licenses/LICENSE-2.0.
- The MOBI 6 binary fixture is generated deterministically in `MobiBinaryIntegrationTest` to avoid redistributing an unrelated commercial ebook. It exercises the Palm Database record directory, MOBI header, uncompressed text record, and section extraction path.
