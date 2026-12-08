p='bench/src/main/java/bench/Bench.java'
s=open(p).read()
old='''		int[] rds = quick ? new int[]{12} : new int[]{12, 20, 32};
		for (int rd : rds) {'''
new='''		if (PLAN.equals("split")) {
			// where does the GPU time go: the normal view of scene A against the same spot looking straight up (no terrain in
			// the frustum), each both pipelined and with CPU and GPU in series
			for (int rd : new int[]{12, 20}) {
				script.add(run(() -> {
					applyOptions(mc, rd);
					mc.options.save();
				}));
				String at = "tp @p " + sc.getProperty("A.x") + " " + sc.getProperty("A.y") + " " + sc.getProperty("A.z") + " " + sc.getProperty("A.yaw") + " ";
				String id = "A_rd" + rd;
				script.add(run(() -> cmd(at + sc.getProperty("A.pitch"))));
				script.add(settle(id, 6, 240));
				script.add(sleep(4));
				for (String[] view : new String[][]{{"view", sc.getProperty("A.pitch")}, {"sky", "-90"}, {"down", "90"}}) {
					script.add(run(() -> cmd(at + view[1])));
					script.add(sleep(3));
					script.add(measure(id + "_" + view[0] + "_fixed", 6, 0));
					script.add(run(() -> syncGpu = true));
					script.add(sleep(1));
					script.add(measure(id + "_" + view[0] + "_sync", 5, 0));
					script.add(run(() -> syncGpu = false));
					script.add(sleep(0.5));
				}
			}
			return;
		}
		int[] rds = quick ? new int[]{12} : new int[]{12, 20, 32};
		for (int rd : rds) {'''
assert old in s
open(p,'w').write(s.replace(old,new))
print("patched")
