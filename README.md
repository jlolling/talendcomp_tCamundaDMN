# Talend Component to evaluate DMN rules inside a Talend job
The underlaying API is Camunda DMN. It is Open Source ands freely usable.
At the moment a wrapper class is created and tested to use the Camunda DMN lib as Talend component.
Additional goal in the implementation is to take care misspelling of variables are detected and do not lead to simply null values.

## Processing
The processing is quite simple.
The component expects and input flow containing all input variables from the decision and an output flow containing all output variables of the decision.
You can configure in the component which column will be used for the output.

The component tries to feed the expected input variables of the decision with the incoming flow columns. 
The component does not check if all input variables of the decision have a corresponding incoming column, because this check fails for decisions which depend on other decisions within one DRG. A missing column simply means the variable is not set; how the decision handles this depends on its expressions. 
The component also checks if the expected output can be matched with the output of the decision definition. If a expected output column cannot be matched with a output variable of the decision, the component will fail with a meaningful error message. 

Variables not used for for the output are simply untouched by the component.

To define the decision you can choose a file (xml file with dmn-extension) or you can take the decision from a resource e.g. if you have the decision within a jar file.
You need to know the final decision table id and set this id in the setting decision-key.
![Here an simple example job](https://github.com/jlolling/talendcomp_tCamundaDMN/blob/master/doc/tCamundaDMN_2_tests_scenario.png)

## Options
* **Cache parsed decision** (new in 1.6): keeps the parsed decision in a JVM wide cache and reuses it, e.g. if the component runs within an iteration. Default: off.
* **Cache results**: keeps the decision results per combination of input values and reuses them for following rows with the same input values. The cache holds at most 10000 results, the least recently used are removed first.
* **Provide an output record anyway also if the decision has no results**: takes care every incoming record leads to at least one outgoing record. The output columns are null in this case.

## Conversion of the results
The results of the decision are converted into the type of the output column:
* **Number into String**: plain number with a dot as decimal separator, without thousands separators and not rounded, e.g. `12345.6789`.
* **String into number**: the whole text must be a number with a dot as decimal separator (commas only as thousands separators). Otherwise the component fails.
* **Number into Integer, Long, Short, Byte**: decimals are cut off. The component fails if the value is out of the range of the type.
* **String into Date**: first the pattern of the column is used, then a list of common patterns. Impossible dates (e.g. month 25) are not accepted. A time zone after the time (`Z`, `UTC`, `GMT`, `+01:00`, `+0100`, `+01`, `@Europe/Berlin`) is respected, without one the time zone of the job is used.
* **FEEL date / date and time into Date**: values without time zone are taken in the time zone of the job.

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
* Return value `ERROR_MESSAGE` is available in the Studio.

### 1.6
* Camunda DMN engine updated from 7.15.0 to 7.24.0. Java 11 is now required.
* The FEEL engine is pinned to 1.19.6. Version 1.19.3, which comes with Camunda 7.24.0, is very slow (it rebuilds its context for every evaluation, see [feel-scala#1108](https://github.com/camunda/feel-scala/pull/1108)).
* New option *Cache parsed decision*.
* Bug fix *Cache results*: different input values could lead to the same cache key and therefore to the result of another row. The cache is now also limited in size.
* **Changed behaviour:** if the decision has no result and *Provide an output record anyway* is set, a not nullable output column now causes an error instead of silently getting null. Set such columns to nullable.
