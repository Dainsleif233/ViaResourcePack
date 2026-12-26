package top.syshub.viarp.cli;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 解析一条命令之后的参数：--name value / --name=value、开关选项与 `--` 终止符。 */
final class CliArguments {

    private final List<String> positionals;
    private final Map<String, String> values;
    private final Set<String> flags;

    private CliArguments(List<String> positionals, Map<String, String> values, Set<String> flags) {
        this.positionals = Collections.unmodifiableList(positionals);
        this.values = Collections.unmodifiableMap(values);
        this.flags = Collections.unmodifiableSet(flags);
    }

    static CliArguments parse(String[] args, int from, Set<String> valueOptions, Set<String> flagOptions)
            throws UsageException {
        List<String> positionals = new ArrayList<String>();
        Map<String, String> values = new LinkedHashMap<String, String>();
        Set<String> flags = new LinkedHashSet<String>();
        boolean optionsEnded = false;
        for (int i = from; i < args.length; i++) {
            String arg = args[i];
            if (arg == null) {
                throw new UsageException("Argument must not be null");
            }
            if (optionsEnded) {
                positionals.add(arg);
                continue;
            }
            if ("--".equals(arg)) {
                optionsEnded = true;
                continue;
            }
            if ("-".equals(arg) || !arg.startsWith("-")) {
                positionals.add(arg);
                continue;
            }
            String name;
            String inlineValue = null;
            if (arg.startsWith("--")) {
                int eq = arg.indexOf('=');
                if (eq >= 0) {
                    name = arg.substring(2, eq);
                    inlineValue = arg.substring(eq + 1);
                } else {
                    name = arg.substring(2);
                }
            } else if ("-h".equals(arg)) {
                name = "help";
            } else {
                throw new UsageException("Unknown option: " + arg);
            }
            if (name.isEmpty()) {
                throw new UsageException("Unknown option: " + arg);
            }
            if (flagOptions.contains(name)) {
                if (inlineValue != null) {
                    throw new UsageException("Option --" + name + " does not take a value");
                }
                if (!flags.add(name)) {
                    throw new UsageException("Option --" + name + " specified more than once");
                }
            } else if (valueOptions.contains(name)) {
                String value = inlineValue;
                if (value == null) {
                    if (i + 1 >= args.length) {
                        throw new UsageException("Option --" + name + " requires a value");
                    }
                    value = args[++i];
                }
                if (value == null || value.isEmpty()) {
                    throw new UsageException("Option --" + name + " requires a value");
                }
                if (values.containsKey(name)) {
                    throw new UsageException("Option --" + name + " specified more than once");
                }
                values.put(name, value);
            } else {
                throw new UsageException("Unknown option: --" + name);
            }
        }
        return new CliArguments(positionals, values, flags);
    }

    List<String> positionals() {
        return positionals;
    }

    String value(String option) {
        return values.get(option);
    }

    boolean flag(String option) {
        return flags.contains(option);
    }
}
