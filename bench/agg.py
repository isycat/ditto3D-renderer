import re
def rd(m):
    d={};order=[]
    for i in (1,2,3):
        for l in open(f'r_{m}_{i}.txt'):
            q=re.match(r'(.*?)\s+min\s+(\S+)\s+median\s+(\S+)',l)
            if q: k=q[1];v=(float(q[2]),float(q[3]))
            elif ': ' in l: k,x=l.rsplit(': ',1);v=(float(x.split()[0]),)*2
            else: continue
            if k not in d: d[k]=v;order.append(k)
            else: d[k]=tuple(map(min,d[k],v))
    return d,order
o,k=rd('old');n,_=rd('new')
for x in k: print(f'{x:46}{o[x][0]:10.3f}{n[x][0]:10.3f}   med{o[x][1]:10.3f}{n[x][1]:10.3f}')
