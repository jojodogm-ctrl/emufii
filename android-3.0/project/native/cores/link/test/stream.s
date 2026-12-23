.syntax unified
.cpu arm7tdmi
.arm
.global _start
.section .text
_start:
  b init
  .org 0xa0
  .ascii "LINKTEST0001"
  .ascii "ZZZE00"
  .byte 0x96
  .org 0xc0
init:
  mov r8, #0xe000000
  mov r0, #0x77
  strb r0, [r8, #3]
  mov r1, #0x04000000
  add r1, r1, #0x100
  mov r2, #0
  strh r2, [r1, #0x34]
  ldr r4, =0x2003
  strh r4, [r1, #0x28]
input:
  ldrh r0, [r1, #0x30]
  tst r0, #2
  bne input
  ands r0, r0, #1
  strb r0, [r8, #2]
  sub r3, r1, #0x100
  mov r2, #0
  strh r2, [r3]
  mov r5, #0x05000000
  moveq r2, #31
  movne r2, #0x7c00
  strh r2, [r5]
  mov r2, #0x80
  strh r2, [r3, #0x84]
  ldr r2, =0x1177
  strh r2, [r3, #0x80]
  mov r2, #2
  strh r2, [r3, #0x82]
  ldr r2, =0xf080
  strh r2, [r3, #0x62]
  ldr r2, =0x8700
  subne r2, r2, #0x100
  strh r2, [r3, #0x64]
  mov r6, #0
  ldr r7, =0xA55A
  ldr r9, =0x5AA5
loop:
  cmp r0, #0
  eoreq r2, r7, r6
  eorne r2, r9, r6
  strh r2, [r1, #0x2a]
  bne wait_start
  mov r5, #0x100
delay2:
  subs r5, r5, #1
  bne delay2
  orr r4, r4, #0x80
  strh r4, [r1, #0x28]
wait_start:
  ldrh r2, [r1, #0x28]
  tst r2, #0x80
  beq wait_start
  mov r2, #1
  strb r2, [r8, #4]
wait_end:
  ldrh r2, [r1, #0x28]
  tst r2, #0x80
  bne wait_end
  mov r2, #0
  strb r2, [r8, #4]
  ldrh r2, [r1, #0x20]
  ldrh r3, [r1, #0x22]
  eor r2, r2, r6
  eor r3, r3, r6
  cmp r2, r7
  cmpeq r3, r9
  bne failed
  add r6, r6, #1
  strb r6, [r8, #0]
  lsr r2, r6, #8
  strb r2, [r8, #1]
  b loop
failed:
  mov r2, #0xee
  strb r2, [r8, #3]
  b failed
  .ltorg
  .ascii "SRAM_V113"
  .org 0x8000
