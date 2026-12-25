import { MOCK_API } from "@/lib/config";

/**
 * Dev mock only: stands in for object storage behind the signed links of `GET /admin/v1/documents/{id}/view`
 * (lib/mock/m2.ts). With the real API the links point at the storage origin instead and this answers 404.
 */
export async function GET(request: Request, { params }: RouteContext<"/dev-storage/[id]">) {
  // NODE_ENV inline so production builds drop the mock import entirely.
  if (process.env.NODE_ENV === "production" || !MOCK_API) return new Response(null, { status: 404 });
  const { mockStorageFile } = await import("@/lib/mock/m2");
  const { id } = await params;
  const sig = new URL(request.url).searchParams.get("X-Amz-Signature");
  const file = mockStorageFile(id, sig);
  if (file.status !== 200 || !file.body) return new Response(null, { status: file.status });
  return new Response(file.body as BodyInit, {
    headers: { "Content-Type": file.contentType!, "Cache-Control": "private, no-store" },
  });
}
