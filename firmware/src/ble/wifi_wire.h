#pragma once
#include <stdint.h>
#include <stddef.h>
// TCP packets: uint16 little-endian length, opcode, content. Max one packet
// at a time. Navigation packet contains an entire existing AA55 frame.
static constexpr size_t MOTO_TCP_MAX=1536;
static constexpr uint16_t MOTO_TCP_PORT=42424;
static bool motoNetWire(const uint8_t *data,size_t len){
    if(len<5 || len>=MOTO_TCP_MAX || data[0]!=0xAA || data[1]!=0x55)return false;
    const size_t n=data[3]|((size_t)data[4]<<8);
    if(n!=len-5)return false;
    switch(data[2]){
        case 1:case 2:case 3:case 4:case 5:case 6:case 7:case 8:case 9:
        case 11:case 13:case 14:return true;
        case 12:return n>=9 && data[13]<=160 && n==9+9u*data[13];
        default:return false;
    }
}
