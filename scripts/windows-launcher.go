package main

import (
	"os"
	"os/exec"
	"path/filepath"
)

// 启动同目录下的 Windows JRE。工作目录固定在解压根，核心和配置才找得到。
func main() {
	root, err := filepath.Abs(filepath.Dir(os.Args[0]))
	if err != nil {
		os.Exit(1)
	}
	java := filepath.Join(root, "runtime", "bin", "javaw.exe")
	if _, err := os.Stat(java); err != nil {
		java = filepath.Join(root, "runtime", "bin", "java.exe")
	}
	if _, err := os.Stat(java); err != nil {
		// 兼容 JRE 多包了一层目录的情况。
		matches, _ := filepath.Glob(filepath.Join(root, "runtime", "*", "bin", "javaw.exe"))
		if len(matches) > 0 {
			java = matches[0]
		}
	}
	app := filepath.Join(root, "app")
	args := []string{
		"-Dfile.encoding=UTF-8",
		"-Dhangxian.home=" + root,
		"-cp", filepath.Join(app, "*"),
		"io.github.thethreedays.singboxclient.desktop.MainKt",
	}
	cmd := exec.Command(java, args...)
	cmd.Dir = root
	cmd.Stdout = os.Stdout
	cmd.Stderr = os.Stderr
	if err := cmd.Run(); err != nil {
		os.Exit(1)
	}
}
