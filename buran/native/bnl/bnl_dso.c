/* Control DSO loaded by the BNL probe through dlopen. */
int bnl_probe_value(void) {
    return 4242;
}

const char *bnl_probe_build(void) {
    return "bnl-stage1";
}
