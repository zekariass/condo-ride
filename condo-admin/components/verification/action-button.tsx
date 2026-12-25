import { cls } from "@/components/ui";

/** What the signed-in person may do on driver and vehicle screens, with the role names to show when not. */
export type Abilities = { decide: boolean; suspend: boolean; needsDecide: string; needsSuspend: string; myRoles: string };

/** A decision button. Without the role it stays visible, disabled, and says which role is needed. */
export function ActionButton({
  label,
  icon,
  allowed,
  needs,
  onClick,
  primary,
  danger,
}: {
  label: string;
  icon: React.ReactNode;
  allowed: boolean;
  needs: string;
  onClick: () => void;
  primary?: boolean;
  danger?: boolean;
}) {
  const style = primary ? cls.btnPrimary : danger ? `${cls.btnDanger} h-10 text-[13px]` : `${cls.btnSecondary} h-10 text-[13px]`;
  return (
    <button type="button" onClick={onClick} disabled={!allowed} title={allowed ? undefined : needs} className={style}>
      {icon}
      {label}
    </button>
  );
}
