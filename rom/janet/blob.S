/* The stdlib's source, built into the ROM (main.c compiles it at boot), and Probe's (compiled when it is first opened). */
    .section .rodata
    .globl ea_janet_src
ea_janet_src:
    .incbin "janet/ea.janet"
    .byte 0
    .globl ea_probe_src
ea_probe_src:
    .incbin "janet/probe.janet"
    .byte 0
