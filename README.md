# Talend component tCamundaDMN

Evaluates DMN decisions for every row of a flow inside a Talend job, with the Camunda DMN engine. The decision comes from a `.dmn` file or from a resource within a jar; no Camunda server is needed. Every result of the decision becomes one output row, converted into the types of the output columns.

![Example job](doc/tCamundaDMN_2_tests_scenario.png)

## Documentation

- [tCamundaDMN](doc/tCamundaDMN.md): settings, preparing the decision in the Camunda Modeler, input and output columns, type conversion, caching, return values, scenarios, troubleshooting
- [Presentation about the component (PDF)](doc/tug_dmn.pdf)

## Compatibility

The component works with Talend Studio and with [Talaxie](https://talaxie.github.io/) ([talaxie.deilink.fr](https://talaxie.deilink.fr)), the open source alternative to Talend Studio.
Since version 1.7 it needs a Studio and job runtime with Java 17 (Talend 8 or Talaxie).

## Build and tests

```bash
mvn clean install       # test, assemble the component into target/components
```

- `TestDMNEngine`, `TestDmnRunner`, `TestDmnRunnerLiteral`: evaluation of decisions.
- `TestTypeUtil`: conversion of the results.
- `TestTemplates`: translates and compiles the javajet templates and generates them with the default settings ([mock-talend-javajet](https://github.com/jlolling/mock-talend-javajet)).
- `TestTemplatesGenerated`: generates the job code from the real templates, compiles and runs it.

## Release notes

### 1.7
* Java 17 is now required.
* **Changed behaviour:** numbers in String columns are no longer formatted with thousands separators and rounded to 3 decimals (`12345.6789` instead of `12,345.679`).
* **Changed behaviour:** texts which are not a number (e.g. `abc`, `12abc` or `1,5`) now cause an error in numeric columns instead of null or a wrong number.
* **Changed behaviour:** dates are parsed strictly. `25/12/2024` is no longer read as month 25, a two-digit year no longer leads to the year 24, and the pattern of one column no longer influences other columns. The time of `2024-12-25T10:15:30` is no longer lost, and `2024-12-25 12:30` is read as hours and minutes instead of minutes and seconds.
* **Changed behaviour:** the time zone in date texts like `2024-12-25T10:15:30Z` is respected, formerly it was ignored.
* **Changed behaviour:** numbers out of the range of an Integer, Long, Short or Byte column now cause an error instead of a wrong number.
* **Changed behaviour:** the output columns are now also checked for decisions with a literal expression.
* Bug fix: results of the FEEL function `date(...)` can be used for Date columns.
* Bug fix: the text `t` is converted to true for Boolean columns.
* Bug fix: double values are converted to BigDecimal without binary rounding noise (`0.1` instead of `0.1000000000000000055...`).
* Bug fix: decisions without any input column can be evaluated.
* Output columns of the types Byte, Character and Object are supported.
* *Cache parsed decision*: a changed DMN file is detected and parsed again.
* Return value `ERROR_MESSAGE` is available in the Studio and is now also set if the decision cannot be loaded.

### 1.6
* Camunda DMN engine updated from 7.15.0 to 7.24.0. Java 11 is now required.
* The FEEL engine is pinned to 1.19.6. Version 1.19.3, which comes with Camunda 7.24.0, is very slow (it rebuilds its context for every evaluation, see [feel-scala#1108](https://github.com/camunda/feel-scala/pull/1108)).
* New option *Cache parsed decision*.
* Bug fix *Cache results*: different input values could lead to the same cache key and therefore to the result of another row. The cache is now also limited in size.
* **Changed behaviour:** if the decision has no result and *Provide an output record anyway* is set, a not nullable output column now causes an error instead of silently getting null. Set such columns to nullable.
