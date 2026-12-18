#if !defined(__aarch64__) || !defined(__ANDROID__) || __ANDROID_API__ != 31
#error Android arm64 API 31 only
#endif

.text
.p2align 4
.globl silver_seed
.hidden silver_seed
.type silver_seed,%function
silver_seed:
    hint #34
    mrs x9, fpcr
    mrs x10, fpsr
    str x9, [x0, #232]
    stp x10, x18, [x0, #240]
    ret
.size silver_seed, .-silver_seed

.p2align 4
.globl silver_switch
.hidden silver_switch
.type silver_switch,%function
silver_switch:
    hint #34
    hint #25
    stp x19, x20, [x0]
    stp x21, x22, [x0, #16]
    stp x23, x24, [x0, #32]
    stp x25, x26, [x0, #48]
    stp x27, x28, [x0, #64]
    stp x29, x30, [x0, #80]
    stp q8,  q9,  [x0, #96]
    stp q10, q11, [x0, #128]
    stp q12, q13, [x0, #160]
    stp q14, q15, [x0, #192]
    mov x9, sp
    mrs x10, fpcr
    mrs x11, fpsr
    stp x9, x10, [x0, #224]
    stp x11, x18, [x0, #240]

    ldp x9, x10, [x1, #224]
    ldp x11, x12, [x1, #240]
    cmp x12, x18
    b.ne silver_bad_context
    tst x9, #15
    b.ne silver_bad_context
    ldp x19, x20, [x1]
    ldp x21, x22, [x1, #16]
    ldp x23, x24, [x1, #32]
    ldp x25, x26, [x1, #48]
    ldp x27, x28, [x1, #64]
    ldp x29, x30, [x1, #80]
    ldp q8,  q9,  [x1, #96]
    ldp q10, q11, [x1, #128]
    ldp q12, q13, [x1, #160]
    ldp q14, q15, [x1, #192]
    msr fpcr, x10
    msr fpsr, x11
    mov sp, x9
    cbz x30, .Lstart
    hint #29
    ret
.Lstart:
    mov x0, x19
    bl silver_enter
    b silver_bad_context
.size silver_switch, .-silver_switch

.section .note.GNU-stack,"",%progbits
