package com.sh4d.autocachecleaner;

interface IShell {
    void destroy() = 16777114;
    String exec(in String[] command, String input) = 1;
}
