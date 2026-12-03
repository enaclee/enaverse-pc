#include <jni.h>
#include <algorithm>
#include <cmath>
#include <vector>
struct Match { double distance; int index; };
static bool less_match(const Match& a,const Match& b){return a.distance<b.distance||(a.distance==b.distance&&a.index<b.index);}
extern "C" JNIEXPORT jintArray JNICALL Java_com_enaclee_enaverse_core_NativeKnn_nativeBatch(JNIEnv* env,jclass,jdoubleArray matrix,jdoubleArray queries,jint d,jint k){
    if(!matrix||!queries||d<1||d>6||k<1||k>32)return nullptr;
    const jsize len=env->GetArrayLength(matrix),qlen=env->GetArrayLength(queries);
    if(len%d||qlen%d||len/d<k||len/d>4032||qlen/d<1||qlen/d>181)return nullptr;
    try{
        std::vector<double> x(static_cast<size_t>(len)),q(static_cast<size_t>(qlen));
        env->GetDoubleArrayRegion(matrix,0,len,x.data());if(env->ExceptionCheck())return nullptr;
        env->GetDoubleArrayRegion(queries,0,qlen,q.data());if(env->ExceptionCheck())return nullptr;
        for(double v:x)if(!std::isfinite(v)||std::abs(v)>1e100)return nullptr;
        for(double v:q)if(!std::isfinite(v)||std::abs(v)>1e100)return nullptr;
        std::vector<Match> heap;heap.reserve(static_cast<size_t>(k));std::vector<jint> out;out.reserve(static_cast<size_t>(qlen/d*k));
        for(int b=0;b<qlen/d;++b){heap.clear();for(int i=0;i<len/d;++i){double sum=0;for(int j=0;j<d;++j){double delta=q[b*d+j]-x[i*d+j];sum+=delta*delta;}Match m{sum,i};if(static_cast<int>(heap.size())<k){heap.push_back(m);std::push_heap(heap.begin(),heap.end(),less_match);}else if(less_match(m,heap.front())){std::pop_heap(heap.begin(),heap.end(),less_match);heap.back()=m;std::push_heap(heap.begin(),heap.end(),less_match);}}std::sort(heap.begin(),heap.end(),less_match);for(auto m:heap)out.push_back(m.index);}
        jintArray r=env->NewIntArray(static_cast<jsize>(out.size()));if(r)env->SetIntArrayRegion(r,0,static_cast<jsize>(out.size()),out.data());return r;
    }catch(...){return nullptr;}
}
