b=$1; shift
for i in 1 2 3; do for m in old new; do timeout 100 ./$b $m $* > r_${m}_$i.txt 2>&1; done; done
