// Existing updater public-domain SHA256 reference, closed unmodified function bodies.
// Source/pin in integrity-source.json; no external crypto/link dependency.
#ifndef MELONDS_WM_DOWNLOAD_BULK_SHA256_H
#define MELONDS_WM_DOWNLOAD_BULK_SHA256_H
#include <cstddef>
#include <cstring>
#include <cstdint>
namespace melonDS::download_play::bulk_sha256 {
typedef unsigned long long u64; typedef unsigned int u32; typedef unsigned char u8;
static const u32 K[64] = {
  0x428a2f98,0x71374491,0xb5c0fbcf,0xe9b5dba5,0x3956c25b,0x59f111f1,0x923f82a4,0xab1c5ed5,
  0xd807aa98,0x12835b01,0x243185be,0x550c7dc3,0x72be5d74,0x80deb1fe,0x9bdc06a7,0xc19bf174,
  0xe49b69c1,0xefbe4786,0x0fc19dc6,0x240ca1cc,0x2de92c6f,0x4a7484aa,0x5cb0a9dc,0x76f988da,
  0x983e5152,0xa831c66d,0xb00327c8,0xbf597fc7,0xc6e00bf3,0xd5a79147,0x06ca6351,0x14292967,
  0x27b70a85,0x2e1b2138,0x4d2c6dfc,0x53380d13,0x650a7354,0x766a0abb,0x81c2c92e,0x92722c85,
  0xa2bfe8a1,0xa81a664b,0xc24b8b70,0xc76c51a3,0xd192e819,0xd6990624,0xf40e3585,0x106aa070,
  0x19a4c116,0x1e376c08,0x2748774c,0x34b0bcb5,0x391c0cb3,0x4ed8aa4a,0x5b9cca4f,0x682e6ff3,
  0x748f82ee,0x78a5636f,0x84c87814,0x8cc70208,0x90befffa,0xa4506ceb,0xbef9a3f7,0xc67178f2 };
static u32 ROR(u32 x,int n){return(x>>n)|(x<<(32-n));}
static void sha256_block(u32 H[8],const u8*p){
  u32 W[64],a,b,c,d,e,f,g,h,t1,t2;int i;
  for(i=0;i<16;i++){W[i]=((u32)p[i*4]<<24)|((u32)p[i*4+1]<<16)|((u32)p[i*4+2]<<8)|p[i*4+3];}
  for(;i<64;i++){u32 s0=ROR(W[i-15],7)^ROR(W[i-15],18)^(W[i-15]>>3),s1=ROR(W[i-2],17)^ROR(W[i-2],19)^(W[i-2]>>10);W[i]=W[i-16]+s0+W[i-7]+s1;}
  a=H[0];b=H[1];c=H[2];d=H[3];e=H[4];f=H[5];g=H[6];h=H[7];
  // NOTE: the big-sigma rotate-XOR terms MUST be parenthesized -- '^' binds looser than '+' in C, so without the
  // parens (h+ROR(e,6))^ROR(e,11)^(ROR(e,25)+...) is computed, producing a wrong (but deterministic) hash.
  for(i=0;i<64;i++){t1=h+(ROR(e,6)^ROR(e,11)^ROR(e,25))+((e&f)^((~e)&g))+K[i]+W[i];t2=(ROR(a,2)^ROR(a,13)^ROR(a,22))+((a&b)^(a&c)^(b&c));h=g;g=f;f=e;e=d+t1;d=c;c=b;b=a;a=t1+t2;}
  H[0]+=a;H[1]+=b;H[2]+=c;H[3]+=d;H[4]+=e;H[5]+=f;H[6]+=g;H[7]+=h;
}
// compute SHA256 of a memory buffer -> 32 bytes out
static void sha256(const u8*data,size_t len,u8 out[32]){
  u32 H[8]={0x6a09e667,0xbb67ae85,0x3c6ef372,0xa54ff53a,0x510e527f,0x9b05688c,0x1f83d9ab,0x5be0cd19};
  size_t i;u64 bitlen=(u64)len*8;
  for(i=0;i+64<=len;i+=64)sha256_block(H,data+i);
  u8 blk[128]={0};size_t rem=len-i;memcpy(blk,data+i,rem);blk[rem]=0x80;
  size_t blen=(rem<56)?64:128;
  for(int k=0;k<8;k++)blk[blen-1-k]=(u8)(bitlen>>(k*8));
  sha256_block(H,blk);if(blen==128)sha256_block(H,blk+64);
  for(int k=0;k<8;k++){out[k*4]=(u8)(H[k]>>24);out[k*4+1]=(u8)(H[k]>>16);out[k*4+2]=(u8)(H[k]>>8);out[k*4+3]=(u8)H[k];}
}
static_assert(sizeof(u32)==4 && sizeof(u64)==8,"SHA256 word geometry");
}
#endif
