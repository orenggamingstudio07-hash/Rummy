import mongoose, { Schema } from 'mongoose';

export interface IPlatformSettings {
  _id: string;
  tournamentsEnabled: boolean;
  privateRoomsEnabled: boolean;
  updatedAt: Date;
  updatedBy?: string;
}

const PlatformSettingsSchema = new Schema<IPlatformSettings>(
  {
    _id: { type: String, required: true },
    tournamentsEnabled: { type: Boolean, required: true, default: true },
    privateRoomsEnabled: { type: Boolean, required: true, default: true },
    updatedAt: { type: Date, default: Date.now },
    updatedBy: { type: String },
  },
  { timestamps: false, versionKey: false }
);

export const PlatformSettings = mongoose.model<IPlatformSettings>(
  'PlatformSettings',
  PlatformSettingsSchema,
  'platform_settings'
);
