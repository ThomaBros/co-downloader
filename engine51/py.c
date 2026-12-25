/* Starts Python with the given arguments (same job as the "python" program). */
extern int Py_BytesMain(int argc, char **argv);
int main(int argc, char **argv) { return Py_BytesMain(argc, argv); }
