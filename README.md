# Compiler Project

For the last delivery (CP3), complete the following sections.

## Participation

The sum of the participations should be 100%, for a group of four elements with balanced participation, this corresponds to 25% participation each.

- [Felipe Bueno de Moraes Araujo Ramos, 202303505] - [30]% 
- [Matilde Ribeiro Antunes Duarte, 202308996] - [30]% 
- [Sérgio Miguel Cardoso Almeida, 202305946] - [10]% 
- [Tomás Silva Sousa, 202303524] - [30]%

## Self-evaluation

This is our proposed evaluation, based on the work developed by the group and by each member, individually:

- Group evaluation: 19,5
- Felipe Ramos - 19,5
- Matilde Duarte - 19,5
- Sérgio Almeida - 12
- Tomás Sousa - 19,5

## Developed extensions

Regarding extensions, in this last checkpoint we worked on the extensions that were missing in the two past checkpoints, and we now think we covered every proposed core feature and extension.

## Declaration of AI Tools Used

Please choose one of the two options  about AI tools use. In case tools where used, enumerate which ones, and the specific use.

Finally, check the box regarding responsibility for the work.

AI tools/services used in this work:

[ ] No AI tools were used.
[x] The following tools were used:
 - [Claude]: [Generated code comments and documentation to improve code readability and maintainability throughout the codebase; Used as a research tool to explore different approaches and techniques for solving implementation challenges and helping navigate through and explaining OLLIR's and JASMIN's documentation; Helped identify and troubleshoot issues during development, particularly with OLLIR and JASMIN generation; Helped, based on the guides of each checkpoint, generate issues to guide our development]
 - [ChatGPT]: [The same use as Claude]
 - [VSCode Copilot]: [Helped generate commit messages]

[x] All content has been reviewed, understood, validated, and we assume full responsibility for the work in this repository.


# Repository Structure

The base repository has several folders, the main ones are:

- `src`: The source folder for the project, you will work here.
- `test`: Folder for your own tests.
- `test-public`: Public tests, similar to the majority of the private tests that will be used for evaluation. **Do not change the contents of this folder.** This folder will be modified by automatic updates during the semester.


The remaining folders are:

- `libs`: Libraries in JAR format, required for the project.
- `libs-jmm`: Java code that can be imported in your Java-- classes. Contains a `java` folder, with the source code, and a `compiled` folder with the same classes, in compiled format. The build system automatically compiles the files inside the `java` folder and stores them in the `compiled` folder.

# Register Allocation

The `-r=<n>` flag drives register allocation:

- `-r=-1` (default): no allocation; OLLIR's original numbering is kept.
- `-r=0`: minimize the number of registers used (search for the smallest k that colors the interference graph).
- `-r=n` (n ≥ 1): try to color with k = n. If uncolorable, compilation aborts with an error indicating the minimum k required.

## Allocation report

The compiler emits a per-method `varName -> jvmSlot` mapping, one block per method:

```
Register allocation: methodName(paramTypes)
  varName -> jvmSlot
  ...
```

**Output channel.** Reports are added to `OllirResult.reports()` as `ReportType.LOG` entries with `Stage.LLIR_OPTIMIZATION`. The `Launcher` iterates all non-error reports after `transformOllir` and prints their messages to stdout, so the mapping is visible from the terminal and accessible programmatically through the `OllirResult` API (e.g., from tests or external tooling).

The report is emitted for **all three modes**, including `-r=-1` (in which case it shows OLLIR's original numbering). Variables are sorted alphabetically.
