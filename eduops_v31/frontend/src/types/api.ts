export interface ApiErrorResponse {
  code: string;
  message: string;
  fieldErrors: Record<string, string>;
  requestId: string;
}

export interface ApiPageResponse<T> {
  rows: T[];
  totalCount: number;
  totals: Record<string, unknown>;
  missingCounts: Record<string, number>;
  page: number;
  size: number;
  asOf: string;
}

export interface AuthMeResponse {
  userId: string;
  loginId: string;
  displayName: string;
  roles: string[];
  permissions: string[];
  mustChangePassword: boolean;
  businessDate: string;
  businessYear: number;
  seasonCode: 'WINTER' | 'FIRST_HALF' | 'SUMMER' | 'SECOND_HALF' | 'UNCLASSIFIED';
}

export interface AdminUserDto {
  id: string;
  loginId: string;
  displayName: string;
  active: boolean;
  mustChangePassword: boolean;
  authVersion: number;
  failedLoginAttempts: number;
  lockedUntil: string | null;
  lastLoginAt: string | null;
  createdAt: string;
  roles: string[];
}

export interface RoleDto {
  code: string;
  name: string;
}

export interface PermissionCatalogItem {
  resource: string;
  action: string;
  label: string;
}

export interface RolesOverviewResponse {
  roles: RoleDto[];
  catalog: PermissionCatalogItem[];
  rolePermissions: Record<string, string[]>;
}

export interface AuditEventRecord {
  id: number;
  actorId: string | null;
  actorLoginId: string | null;
  action: string;
  targetType: string | null;
  targetId: string | null;
  outcome: string;
  requestId: string;
  safeDetails: string | null;
  occurredAt: string;
}

export interface UserListPreference {
  menuKey: string;
  historyType: string;
  visibleColumns: string[];
  pageSize: number;
}
