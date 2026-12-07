// Minimal Helm-compatible renderer (text/template + the handful of Helm/Sprig functions the chart uses). NOT Helm: it exists to catch template syntax
// errors, undefined functions/values, and invalid YAML in the output when no helm binary is available.
package main

import (
	"bytes"
	"encoding/json"
	"fmt"
	"os"
	"os/exec"
	"path/filepath"
	"reflect"
	"sort"
	"strconv"
	"strings"
	"text/template"
)

func toYAML(v interface{}) string {
	b, _ := json.Marshal(v)
	cmd := exec.Command("python3", "-I", "-c", "import sys,json,yaml;sys.stdout.write(yaml.safe_dump(json.load(sys.stdin),default_flow_style=False,sort_keys=True))")
	cmd.Stdin = bytes.NewReader(b)
	out, err := cmd.Output()
	if err != nil {
		panic(err)
	}
	return strings.TrimSuffix(string(out), "\n")
}

func empty(v interface{}) bool {
	if v == nil {
		return true
	}
	rv := reflect.ValueOf(v)
	switch rv.Kind() {
	case reflect.String, reflect.Map, reflect.Slice, reflect.Array:
		return rv.Len() == 0
	case reflect.Bool:
		return !rv.Bool()
	case reflect.Float64, reflect.Int, reflect.Int64:
		return rv.Float() == 0 && rv.Kind() == reflect.Float64 || rv.Kind() != reflect.Float64 && rv.Int() == 0
	}
	return false
}

func main() {
	chartDir, valuesJSON := os.Args[1], os.Args[2]
	var values, chart map[string]interface{}
	must(json.Unmarshal(read(valuesJSON), &values))
	must(json.Unmarshal(read(os.Args[3]), &chart))
	rel := map[string]interface{}{"Name": "avb", "Namespace": "alphavyne", "Service": "Helm", "Revision": 1, "IsInstall": true, "IsUpgrade": false}
	data := map[string]interface{}{"Values": values, "Release": rel,
		"Chart": map[string]interface{}{"Name": chart["name"], "Version": chart["version"], "AppVersion": chart["appVersion"]},
		"Capabilities": map[string]interface{}{"KubeVersion": map[string]interface{}{"Version": "v1.29.0", "Major": "1", "Minor": "29"}}}
	t := template.New("chart").Option("missingkey=error")
	var funcs template.FuncMap
	funcs = template.FuncMap{
		"include": func(name string, d interface{}) (string, error) {
			var b bytes.Buffer
			err := t.ExecuteTemplate(&b, name, d)
			return b.String(), err
		},
		"toYaml": toYAML,
		"quote": func(v ...interface{}) string {
			var s []string
			for _, x := range v {
				if x != nil {
					s = append(s, strconv.Quote(fmt.Sprint(x)))
				}
			}
			return strings.Join(s, " ")
		},
		"default": func(d interface{}, g ...interface{}) interface{} {
			if len(g) == 0 || empty(g[0]) {
				return d
			}
			return g[0]
		},
		"required": func(msg string, v interface{}) (interface{}, error) {
			if empty(v) {
				return nil, fmt.Errorf("%s", msg)
			}
			return v, nil
		},
		"fail": func(msg string) (string, error) { return "", fmt.Errorf("%s", msg) },
		"nindent": func(n int, s string) string {
			pad := strings.Repeat(" ", n)
			return "\n" + pad + strings.ReplaceAll(s, "\n", "\n"+pad)
		},
		"indent": func(n int, s string) string {
			pad := strings.Repeat(" ", n)
			return pad + strings.ReplaceAll(s, "\n", "\n"+pad)
		},
		"trunc": func(n int, s string) string {
			if len(s) > n {
				return s[:n]
			}
			return s
		},
		"trimSuffix": func(suf, s string) string { return strings.TrimSuffix(s, suf) },
		"list":       func(v ...interface{}) []interface{} { return v },
		"int": func(v interface{}) int {
			switch x := v.(type) {
			case float64:
				return int(x)
			case int:
				return x
			case string:
				i, _ := strconv.Atoi(x)
				return i
			}
			return 0
		},
		"hasKey": func(m map[string]interface{}, k string) bool { _, ok := m[k]; return ok },
		"toString": func(v interface{}) string { return fmt.Sprint(v) },
		"lower":    strings.ToLower,
		"upper":    strings.ToUpper,
	}
	t.Funcs(funcs)
	files, _ := filepath.Glob(filepath.Join(chartDir, "templates", "*"))
	sort.Strings(files)
	for _, f := range files {
		if strings.HasSuffix(f, ".tpl") || strings.HasSuffix(f, ".yaml") {
			_, err := t.New(filepath.Base(f)).Parse(string(read(f)))
			must(err)
		}
	}
	failed := false
	for _, f := range files {
		if !strings.HasSuffix(f, ".yaml") {
			continue
		}
		var b bytes.Buffer
		if err := t.ExecuteTemplate(&b, filepath.Base(f), data); err != nil {
			fmt.Fprintf(os.Stderr, "RENDER ERROR %s: %v\n", filepath.Base(f), err)
			failed = true
			continue
		}
		fmt.Printf("# Source: %s\n%s\n---\n", filepath.Base(f), b.String())
	}
	if failed {
		os.Exit(1)
	}
}

func read(p string) []byte { b, err := os.ReadFile(p); must(err); return b }
func must(err error) {
	if err != nil {
		fmt.Fprintln(os.Stderr, err)
		os.Exit(2)
	}
}
