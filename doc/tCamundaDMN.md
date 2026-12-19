# tCamundaDMN

Talend component that evaluates DMN decisions (Decision Model and Notation) for every row of a flow. The decisions are modelled with the [Camunda Modeler](https://camunda.com/download/modeler/) and evaluated inside the job with the Camunda DMN engine; no Camunda server is needed.

> **Applies to:** component version 1.7 (`pom.xml`), Camunda DMN engine 7.24.0, code state December 2026.

## Contents

1. [How it works](#how-it-works)
2. [Installation](#installation)
3. [Quick start](#quick-start)
4. [Basic settings](#basic-settings)
5. [Preparing the decision in the Camunda Modeler](#preparing-the-decision-in-the-camunda-modeler)
6. [Input and output columns](#input-and-output-columns)
7. [Number of output rows](#number-of-output-rows)
8. [Type conversion of the results](#type-conversion-of-the-results)
9. [Caching](#caching)
10. [Return values and error handling](#return-values-and-error-handling)
11. [Scenarios](#scenarios)
12. [Migrating from version 1.6 and older](#migrating-from-version-16-and-older)
13. [Known limitations](#known-limitations)
14. [Troubleshooting](#troubleshooting)

## How it works

1. **Load:** at the start of the subjob the decision is read from a `.dmn` file or from a resource in the classpath and parsed. The component checks that every output column exists in the decision.
2. **Evaluate:** for every incoming row the input columns are passed to the decision as variables.
3. **Output:** for every result of the decision one row is written. It contains the values of the incoming row and the results of the decision.

The component needs one input flow and can have one output flow.

## Installation

- The component needs a Talend Studio and a job runtime with **Java 17** (Talend 8 or [Talaxie](https://talaxie.github.io/)).
- Download the component from the [Releases](https://github.com/jlolling/talendcomp_tCamundaDMN/releases) of the project, or build it with `mvn clean install` (folder `target/components/tCamundaDMN`).
- Copy the folder `tCamundaDMN` into the user component folder of your Studio. It contains the component and its libraries.
- After a restart the component is in the palette under **Camunda**.

## Quick start

The example uses the decision [surcharge_example.dmn](../src/test/resources/surcharge_example.dmn) of this project. It calculates the surcharge for a product.

1. Place a `tFixedFlowInput`, a `tCamundaDMN` and a `tLogRow` in the job and connect them with *Main* flows.
2. Schema of the input: `material`, `finish`, `foiling` (String), `width`, `length` (Integer).
3. Schema of `tCamundaDMN`: the same columns and additionally `surcharge` (Integer).
4. **Source for the DMN file:** *Read from file (\*.dmn)*, **DMN File path:** `"/path/to/surcharge_example.dmn"`
5. **Key of the final decision:** `"surcharges"`
6. **Configure Output Variables:** activate *Fill column from result* for `surcharge`.
7. Run the job.

![Example job with its settings](tCamundaDMN_surcharge_job.png)

The screenshot shows an older version, the option *Cache parsed decision* is missing there.

Some results:

| material | finish | foiling | width | length | surcharge |
|---|---|---|---|---|---|
| Stahl | poliert | null | 2500 | 6000 | 46 (20 + 10 + 10 + 6) |
| Gold | null | Papierlage | 1000 | 1000 | 130 (100 + 30) |
| Aluminium | lackiert | null | 1000 | 1000 | 40 (-10 + 50) |
| Holz | null | null | 500 | 500 | no output row, no rule matches |

## Basic settings

The column *Input* names the kind of field:

| Input | Meaning |
|---|---|
| **Java code** (type) | Text field. The content is put into the generated job code as a Java expression of the given type: text in double quotes (`"surcharges"`). Context variables, `globalMap` values and method calls are possible (`context.dmn_file`). |
| **Selection** | One value of a list. |
| **Check box** | On or off. |
| **Table** | One row per column of the schema. |

Selections, check boxes and the table are fixed when the job code is generated and cannot be set by a context variable.

| Setting (UI label) | Internal name | Input | Required | Default | Description |
|---|---|---|---|---|---|
| Schema | `SCHEMA` | Schema | | – | All input columns and the columns for the results. See [Input and output columns](#input-and-output-columns). |
| Source for the DMN file | `DMN_SOURCE` | Selection | yes | Read from file | *Read from file (\*.dmn)* or *Read from resource (e.g. from a file within a jar)*. |
| DMN Resource name | `RESOURCE_NAME` | Java code (String) | yes | – | Only with *Read from resource*: name of the resource in the classpath of the job. It must start with `/`, for example `"/rules/surcharge.dmn"`. |
| DMN File path | `FILE_PATH` | Java code (String, file path) | yes | – | Only with *Read from file*: the DMN file. |
| Key of the final decision | `DECISION_KEY` | Java code (String) | yes | `"decision"` | The **Id** (not the name) of the decision to evaluate. If it depends on other decisions, they are evaluated too. See [Decision key](#decision-key). |
| Cache parsed decision (reused e.g. in iterations) | `CACHE_DECISION` | Check box | yes | off | See [Caching](#caching). |
| Provide an output record anyway also if the decision has no results | `PROVIDE_EMPTY_OUTPUT_IF_DECISION_HAS_NO_RESULT` | Check box | yes | off | On: every incoming row gives at least one output row. See [Number of output rows](#number-of-output-rows). |
| Cache results | `CACHE_RESULTS` | Check box | yes | off | See [Caching](#caching). |
| Configure Output Variables | `COLUMN_CONFIG` | Table | | all off | *Fill column from result* marks the columns that get their value from the decision. All other columns are input columns. |

There are no advanced settings besides the release label.

## Preparing the decision in the Camunda Modeler

Create the decision as a DMN diagram for Camunda Platform 7 and save it as `.dmn` file.

### Decision key

The decision key is the **Id** of the decision in the properties panel:

![Decision key in the modeler](modeller_find_decision_key.png)

### Input variables

The name of the variable must be the name of the column in the schema, including upper and lower case. There are two ways:

- **Input Variable:** the name of the column, *Expression* stays empty (as in the picture).
- **Expression:** a name or an expression with one or more columns, for example `width` or `width * length`.

![Configuration of an input variable](camunda_modeller_input_var.png)

The label of the column in the decision table (*Finish* in the picture) is only a text and not used by the component.

### Output variables

The **Output Name** must be the name of the column in the schema:

![Configuration of an output variable](camunda_modeller_output_var_config.png)

For a decision with a literal expression instead of a table it is the name of its variable.

### Hit policy

The hit policy decides how many results a decision table has if more than one rule matches:

![Hit policy](camunda_modeller_choose_hitpolicy.png)

| Hit policy | Output rows |
|---|---|
| Unique | At most one. The component fails if more than one rule matches. |
| First | At most one, the first matching rule. |
| Any | At most one. The component fails if the matching rules have different results. |
| Rule order | One per matching rule. |
| Collect | One per matching rule. |
| Collect with Sum, Min, Max or Count | One row with the aggregated value. |

The hit policies *Priority* and *Output order* are not supported by the Camunda engine.

## Input and output columns

The schema contains all columns. The table *Configure Output Variables* decides about their use:

| *Fill column from result* | Use |
|---|---|
| off | **Input column:** the value of the incoming row is passed to the decision under the name of the column and also written to the output flow. Columns the decision does not use are simply passed through. The incoming flow must have these columns. |
| on | **Output column:** gets its value from the result of the decision. The decision must have an output variable with this name. |

**Misspelled output columns** are found at the start: the component fails with a message if an output column has no output variable in the final decision.

**Missing input columns are not reported.** The variable is then not set (null), and usually no rule matches. The component cannot check this, because the final decision can depend on results of other decisions which are no columns of the flow. If a decision unexpectedly has no results, check the names of the input columns first.

## Number of output rows

| Results of the decision | Output rows |
|---|---|
| one | one |
| several (*Collect*, *Rule order*) | one per result, the input columns are repeated |
| none | none. With *Provide an output record anyway* one row, whose output columns are null |

The output columns must be **nullable** if the option is used, otherwise the component fails if there is no result.

## Type conversion of the results

The results are converted into the type of the output column. Supported types: String, Integer, Long, Short, Byte, Double, Float, BigDecimal, Boolean, Date, Character and Object (the result without conversion).

| Result | Column type | Conversion |
|---|---|---|
| Number | String | Plain number with a dot as decimal separator, without thousands separators, not rounded and without trailing zeros: `12345.6789` |
| Number | Integer, Long, Short, Byte | Decimals are cut off (`12.7` becomes `12`). The component fails if the number is out of the range of the type. |
| Text | numeric types | The whole text must be a number with a dot as decimal separator. Commas are only accepted as thousands separators (`1,234.5`). `abc`, `12abc` and `1,5` are errors. |
| Text | Boolean | true: `true`, `t`, `1`, `yes`, `y`, `ja`, `j`, `oui`, `sí`, `да`, `ok`, `x` (upper and lower case). Every other text is false. |
| Number | Boolean | true for numbers from 1 on, otherwise false |
| Text | Date | See [Dates](#dates) |
| FEEL date, date and time | Date | Values without time zone are taken in the time zone of the job, a date gets the time 00:00 |
| Date | String | `yyyy-MM-dd HH:mm:ss.SSS` |
| Empty text | all types except Object | null |

If a result is null and the column is not nullable, the component fails.

### Dates

A text is read with the date pattern of the column. If it does not fit, a list of common patterns is tried, for example `yyyy-MM-dd`, `dd.MM.yyyy`, `MM/dd/yyyy`, `dd/MM/yyyy` and `yyyyMMdd`. Month names are expected in English. Impossible dates (month 25, 31st of February) are not accepted.

- **Ambiguous dates:** `04/05/2024` is read as 5th of April, because `MM/dd/yyyy` comes first. Set the pattern of the column to avoid this.
- **Time:** can follow the date after a space or `T`, with or without seconds and fractions of a second: `2024-12-25 12:30`, `2024-12-25T10:15:30.123`, `2024-12-25 02:30 PM`.
- **Time zone:** can follow the time: `Z`, `UTC`, `GMT`, `+01:00`, `+0100`, `+01`, `+01:00[Europe/Berlin]` or `@Europe/Berlin`. Without one the time zone of the job is used.

## Caching

| Option | What is kept | When it helps |
|---|---|---|
| Cache parsed decision | The parsed decision, for all `tCamundaDMN` in the JVM. A DMN file is parsed again if its size or modification time has changed. A resource is never read again. | The component runs in an iteration, or the same decision is used several times. |
| Cache results | The results per combination of **all** input column values, for this run of the component. At most 10000 combinations, the least recently used are removed first. | Many rows with the same input values. |

*Cache results* also uses the columns that are only passed through. With a unique column (for example an id) in the schema there are no repeated combinations, and the cache has no effect. Do not use it if the decision depends on the current time (FEEL functions `now()` and `today()`).

## Return values and error handling

| Name | Type | Available | Description |
|---|---|---|---|
| `NB_LINE` | Integer | after | Number of rows written to the output flow. 0 without output flow. |
| `COUNT_CURRENT_DECISION_RESULT_RECORDS` | Integer | flow | Number of results of the decision for the current row. 0 if there is no result, also if an output row is provided anyway. |
| `ERROR_MESSAGE` | String | after | The message if the check of the output columns, the evaluation or the conversion of a result failed. It is not set if the decision cannot be loaded. |

Read them with `((Integer) globalMap.get("tCamundaDMN_1_NB_LINE"))`.

Every error stops the subjob; there is no *Die on error* option and no reject flow. Use *OnSubjobError* or *OnComponentError*, or a `tLogCatcher`, to react to it.

## Scenarios

### Several results and no result

The first subjob evaluates a decision with the hit policy *Collect*: two rules match, so one incoming row becomes two output rows. In the second subjob no rule matches, but *Provide an output record anyway* is on: there is one output row, its `surcharge` is null. The column `id` is not used by the decision and passed through.

![Job with several results and without result](tCamundaDMN_2_tests_scenario.png)

The decision is [collect_sum_example.dmn](../src/test/resources/collect_sum_example.dmn), key `"surcharge"`.

### Decisions that depend on each other

In [drg_dishes.dmn](../src/test/resources/drg_dishes.dmn) the decision `beverages` needs the result `desiredDish` of the decision `dish`:

- **Key of the final decision:** `"beverages"`. The engine evaluates `dish` first.
- **Input columns:** the inputs of *both* decisions: `season`, `guestCount` and `guestsWithChildren`. `desiredDish` is no column of the incoming flow.
- **Output columns:** only the output variables of the final decision: `beverages` and `alternativeVar`.

### Rules shipped with the job

To deploy the rules together with the job, put the `.dmn` file into a jar, load the jar with `tLibraryLoad` and use *Read from resource* with the path inside the jar, for example `"/rules/surcharge.dmn"`.

## Migrating from version 1.6 and older

Version 1.7 no longer delivers wrong values silently. Check these points in existing jobs:

- Numbers in String columns look different: `12345.6789` instead of `12,345.679`.
- Texts that are not a number, and numbers out of the range of the column type, now stop the job.
- Texts with dates are read strictly, and their time zone is respected.
- Output columns are also checked for decisions with a literal expression.
- Java 17 is required.

All changes are in the [release notes](../README.md#release-notes).

## Known limitations

- Output columns of the types `byte[]`, `List`, `Document` and Dynamic are not supported. Use *Object* for lists.
- Abbreviated time zones other than `UTC` and `GMT` (for example `CET`) in date texts can be ignored without a message.
- Missing input columns are not reported, see [Input and output columns](#input-and-output-columns).

## Troubleshooting

| Message or effect | Cause and solution |
|---|---|
| `Unable to find decision with id '...' in model` | *Key of the final decision* is not the Id of a decision in the file. Often the name was used instead of the Id. |
| `File: ... does not exist or cannot be read` | *DMN File path* is wrong. The message contains the absolute path. |
| `Resource: ... not available` | The resource is not in the classpath, or its name does not start with `/`. |
| `Talend outgoing schema column: ... has no output variable within the decision: ...` | The column has no output variable with the same name in the final decision, or *Fill column from result* is activated for the wrong column. |
| `Hit policy 'UNIQUE' only allows a single rule to match` | More than one rule matches. Correct the rules or choose another hit policy. |
| `The hit policy '...' ... is not supported` | *Priority* and *Output order* do not work with the Camunda engine. |
| `For column: ... the decision has no result and therefore provides null but column is configured as not nullable` | *Provide an output record anyway* is used with a not nullable output column. Set it to nullable. |
| `For column: ... null value detected but column is configured as not nullable` | The matching rule has no value for this output. Set the column to nullable or complete the rule. |
| `Cannot convert: "..." into a number` | The result is not a number, for example with a decimal comma. Correct the decision or use a String column. |
| `Cannot convert: ... into Integer, the value is out of range` | Use a larger type, for example Long or BigDecimal. |
| No output rows | No rule matches. Check the names of the input columns (upper and lower case) and their values. |
