// RGB565 PackBits; each token has length-1 in low 7 bits.
// High bit = repeated 16-bit pixel, otherwise N literal LE pixels.
static size_t shotEncode(const uint16_t *raw, size_t n, uint8_t *out) {
    size_t i=0,k=0;
    auto run=[&](size_t pos)->size_t {
        size_t r=1;
        while(r<128 && pos+r<n && raw[pos+r]==raw[pos]) ++r;
        return r;
    };
    auto put=[&](uint16_t v){out[k++]=(uint8_t)v;out[k++]=(uint8_t)(v>>8);};
    while(i<n){
        size_t r=run(i);
        if(r>=2){
            out[k++]=0x80|(uint8_t)(r-1);put(raw[i]);i+=r;
        }else{
            size_t a=i++;
            while(i<n && i-a<128 && run(i)<2)++i;
            out[k++]=(uint8_t)(i-a-1);
            for(size_t j=a;j<i;++j)put(raw[j]);
        }
    }
    return k;
}
static uint32_t shotCRC(const uint8_t *p,size_t n){
    uint32_t crc=~0u;
    while(n--){
        crc^=*p++;
        for(int bit=0;bit<8;bit++)crc=(crc>>1)^((crc&1)?0xEDB88320u:0u);
    }
    return ~crc;
}
